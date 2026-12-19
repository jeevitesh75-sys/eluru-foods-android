package shop.elurufoods.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.ByteArrayOutputStream;

public class MainActivity extends Activity {
    /** True while the app is on screen. PushService uses it so it does not ring when you are already looking at the app. */
    static volatile boolean visible = false;

    private static final int REQ_FILE = 11;
    private static final int REQ_NOTIF = 12;
    private static final int REQ_LOC = 13;

    private WebView web;
    private String lastUrl = BuildConfig.START_URL;
    private String nativeJs = "";
    private ValueCallback<Uri[]> fileCb;
    private GeolocationPermissions.Callback geoCb;
    private String geoOrigin;
    private long pausedAt = 0;
    private boolean googleBusy = false;
    private boolean pickerBusy = false;   // photo picker is open: do not reload the page when we come back

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#000000"));

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        setContentView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        try {
            InputStream in = getAssets().open("native.js");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            nativeJs = out.toString("UTF-8");
        } catch (Exception ignored) { }

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " EluruApp/" + BuildConfig.ROLE);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());

        web.loadUrl(targetFrom(getIntent()));
        askNotificationPermission();
    }

    private String targetFrom(Intent i) {
        String u = i == null ? null : i.getStringExtra("url");
        if (u != null) {
            Uri p = Uri.parse(u);
            String h = p.getHost();
            if (h != null && h.endsWith("elurufoods.shop")) return u;
        }
        return lastUrl;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i != null && i.getStringExtra("url") != null) web.loadUrl(targetFrom(i));
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        RingService.stop(this);   // opening the app stops the alarm
        web.onResume();
        // After the app sat in the background, the page's live order connection is stale: reload so new orders show at once
        if (pausedAt > 0 && !googleBusy && !pickerBusy && System.currentTimeMillis() - pausedAt > 20000) {
            String u = web.getUrl();
            if (u != null && u.startsWith("http")) web.reload();
        }
        pausedAt = 0;
        pickerBusy = false;
    }

    @Override
    protected void onPause() {
        visible = false;
        pausedAt = System.currentTimeMillis();
        web.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    // ---------- permissions ----------
    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        } else {
            askBatteryOnce();
        }
    }

    private void askBatteryOnce() {
        if (!BuildConfig.RINGS) return;
        final SharedPreferences sp = getSharedPreferences("eluru", MODE_PRIVATE);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm.isIgnoringBatteryOptimizations(getPackageName()) || sp.getBoolean("batAsked", false)) return;
        new AlertDialog.Builder(this)
                .setTitle("Allow alerts when the app is closed")
                .setMessage("To ring for every new order even when the app is closed, please tap Allow on the next screen (battery: unrestricted).")
                .setCancelable(false)
                .setPositiveButton("Continue", (d, w) -> {
                    sp.edit().putBoolean("batAsked", true).apply();
                    try {
                        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_NOTIF) askBatteryOnce();
        if (code == REQ_LOC && geoCb != null) {
            boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
            geoCb.invoke(geoOrigin, ok, false);
            geoCb = null;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    // ---------- web view ----------
    private void js(final String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    private void openExternal(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException | SecurityException ignored) { }
    }

    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            if (!r.isForMainFrame()) return false;
            Uri u = r.getUrl();
            String sch = u.getScheme() == null ? "" : u.getScheme();
            String host = u.getHost() == null ? "" : u.getHost();
            if (sch.equals("http") || sch.equals("https")) {
                if (host.endsWith("elurufoods.shop") || host.endsWith("firebaseapp.com")
                        || host.endsWith("gstatic.com") || host.endsWith("googleapis.com")) return false;
                // PayConfirm pay page (free tunnel or your own domain): stay inside the app
                if (host.endsWith("trycloudflare.com")
                        || (sch.equals("https") && u.getPath() != null && u.getPath().startsWith("/pay/"))) return false;
            }
            openExternal(u);   // tel:, whatsapp, maps, upi, other websites
            return true;
        }

        @Override
        public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
            if (url != null && url.startsWith("http")) lastUrl = url;
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            if (url != null && url.startsWith("http") && !nativeJs.isEmpty()) v.evaluateJavascript(nativeJs, null);
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (!r.isForMainFrame()) return;
            String html = "<html><body style='background:#000;color:#fff;font-family:sans-serif;text-align:center;padding-top:30vh'>"
                    + "<h2>No internet</h2><p>Check your connection and try again.</p>"
                    + "<button style='padding:14px 28px;font-size:18px;border:0;border-radius:10px;background:#f5c542' onclick='Android.retry()'>Try again</button>"
                    + "</body></html>";
            v.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
        }
    }

    private class Chrome extends WebChromeClient {
        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
            if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                cb.invoke(origin, true, false);
            } else {
                geoCb = cb;
                geoOrigin = origin;
                ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
            }
        }

        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
            if (fileCb != null) fileCb.onReceiveValue(null);
            fileCb = cb;
            pickerBusy = true;
            try {
                startActivityForResult(p.createIntent(), REQ_FILE);
            } catch (Exception e) {
                fileCb = null;
                pickerBusy = false;
                return false;
            }
            return true;
        }
    }

    // ---------- bridge used by the website code (assets/native.js) ----------
    private class Bridge {
        @JavascriptInterface
        public String role() { return BuildConfig.ROLE; }

        @JavascriptInterface
        public void retry() { runOnUiThread(() -> web.loadUrl(lastUrl)); }

        @JavascriptInterface
        public void registerPush(String uid) {
            try {
                FirebaseMessaging.getInstance().getToken().addOnCompleteListener(t -> {
                    if (t.isSuccessful() && t.getResult() != null) {
                        js("window.__eluruToken&&window.__eluruToken(" + JSONObject.quote(t.getResult()) + ")");
                    }
                });
            } catch (Throwable e) {
                // google-services.json missing: the app still works, only alerts are off
            }
        }

        @JavascriptInterface
        public void googleSignIn() { runOnUiThread(MainActivity.this::doGoogle); }
    }

    private void googleResult(String token, String err) {
        googleBusy = false;
        js("window.__eluruGoogle&&window.__eluruGoogle(" + (token == null ? "null" : JSONObject.quote(token)) + ","
                + (err == null ? "null" : JSONObject.quote(err)) + ")");
    }

    private void doGoogle() {
        googleBusy = true;
        int id = getResources().getIdentifier("default_web_client_id", "string", getPackageName());
        if (id == 0) {
            googleResult(null, "Google login is not set up in this app yet (google-services.json missing).");
            return;
        }
        try {
            GetSignInWithGoogleOption opt = new GetSignInWithGoogleOption.Builder(getString(id)).build();
            GetCredentialRequest req = new GetCredentialRequest.Builder().addCredentialOption(opt).build();
            CredentialManager.create(this).getCredentialAsync(this, req, new CancellationSignal(),
                    ContextCompat.getMainExecutor(this),
                    new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override
                        public void onResult(GetCredentialResponse r) {
                            Credential c = r.getCredential();
                            if (c instanceof CustomCredential
                                    && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                                GoogleIdTokenCredential g = GoogleIdTokenCredential.createFrom(((CustomCredential) c).getData());
                                googleResult(g.getIdToken(), null);
                            } else {
                                googleResult(null, "Unexpected login response");
                            }
                        }

                        @Override
                        public void onError(GetCredentialException e) {
                            googleResult(null, e.getClass().getSimpleName() + ": " + e.getMessage());
                        }
                    });
        } catch (Throwable e) {
            googleResult(null, String.valueOf(e.getMessage()));
        }
    }
}

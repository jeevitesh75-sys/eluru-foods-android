package shop.elurufoods.app;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/** Receives push messages, also when the app is closed. */
public class PushService extends FirebaseMessagingService {

    @Override
    public void onMessageReceived(RemoteMessage m) {
        Map<String, String> d = m.getData();
        String type = d.get("type");
        String title = d.get("title");
        String body = d.get("body");
        String url = d.get("url");

        if (type == null) {
            RemoteMessage.Notification n = m.getNotification();
            if (n == null) return;
            type = "info";
            title = n.getTitle();
            body = n.getBody();
        }

        // App is open on screen: the page already shows the update and plays its own sound.
        if (MainActivity.visible) return;

        if ("ring".equals(type) && BuildConfig.RINGS) {
            RingService.start(this, title, body, url);
        } else {
            Notifier.show(this, title, body, url);
        }
    }

    @Override
    public void onNewToken(String token) {
        // The page asks for a fresh token every time the app opens and the user is logged in.
    }
}

package shop.elurufoods.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

/** Normal (quiet) notifications, used for order updates. */
final class Notifier {
    static final String CH_UPDATES = "updates";

    static PendingIntent openApp(Context c, String url, int req) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (url != null) i.putExtra("url", url);
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void show(Context c, String title, String body, String url) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CH_UPDATES, "Order updates", NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
            int id = (int) (System.currentTimeMillis() & 0x7fffffff);
            NotificationCompat.Builder b = new NotificationCompat.Builder(c, CH_UPDATES)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(title == null ? c.getString(R.string.app_name) : title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setAutoCancel(true)
                    .setContentIntent(openApp(c, url, id));
            NotificationManagerCompat.from(c).notify(id, b.build());
        } catch (SecurityException ignored) {
            // notification permission not granted
        }
    }

    private Notifier() {}
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine.gecko;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import org.mozilla.geckoview.WebNotification;
import org.mozilla.geckoview.WebNotificationDelegate;
import org.telegram.messenger.R;

import java.util.HashMap;
import java.util.Map;

/**
 * Shows notifications from websites the user allowed (website notifications are refused by default,
 * see GeckoPermissions). Tapping one opens the site in the browser.
 */
final class WebNotifications implements WebNotificationDelegate {

    static final String CHANNEL = "conuse_web_sites";
    private final Context context;
    private final Map<String, Integer> ids = new HashMap<>();
    private int next = 7300;

    WebNotifications(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public void onShowNotification(WebNotification n) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Website notifications", NotificationManager.IMPORTANCE_DEFAULT));
        }
        String key = n.tag != null && !n.tag.isEmpty() ? n.tag : String.valueOf(next);
        Integer id = ids.get(key);
        if (id == null) {
            id = next++;
            ids.put(key, id);
        }
        Intent open = new Intent(context, com.conuse.browser.ui.BrowserHostActivity.class)
                .setAction(Intent.ACTION_VIEW)
                .setData(android.net.Uri.parse(n.origin != null ? n.origin : "about:blank"));
        PendingIntent pi = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(n.title)
                .setContentText(n.text)
                .setSubText(n.origin)
                .setAutoCancel(true)
                .setSilent(n.silent)
                .setContentIntent(pi);
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignore) {
            // POST_NOTIFICATIONS not granted
        }
    }

    @Override
    public void onCloseNotification(WebNotification n) {
        Integer id = ids.remove(n.tag);
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (id != null && nm != null) {
            nm.cancel(id);
        }
    }
}

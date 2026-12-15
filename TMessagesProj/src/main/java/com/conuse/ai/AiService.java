/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.telegram.messenger.R;
import org.telegram.ui.LaunchActivity;

/**
 * Foreground service that keeps the app process (and Telegram's connection) alive while the
 * auto-reply engine is ON, or while {@link com.conuse.push.KeepAlive} needs the background connection
 * (no push). One service for both, so the phone shows one quiet notification. It does no work itself.
 */
public class AiService extends Service {

    private static final String CHANNEL = "conuse_ai_engine";
    private static final int NOTIFICATION_ID = 0x6E5A1;

    /** Battery update: the service runs only while auto-reply or keep-alive needs it. */
    public static boolean needed() {
        return AiSettings.isMasterOn() || com.conuse.push.KeepAlive.wanted();
    }

    /** Starts or stops the service to match {@link #needed()}. */
    public static void refresh(Context context) {
        if (needed()) {
            start(context);
        } else {
            stop(context);
        }
    }

    public static void start(Context context) {
        try {
            ContextCompat.startForegroundService(context, new Intent(context, AiService.class));
        } catch (Throwable ignore) {
            // background start not allowed right now; LaunchActivity starts it on next open
        }
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context, AiService.class));
        } catch (Throwable ignore) {
        }
    }

    public static boolean isIgnoringBatteryOptimizations(Context context) {
        if (Build.VERSION.SDK_INT < 23) {
            return true;
        }
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    /** Opens Android's "allow Conuse to run in the background" prompt. */
    public static void requestIgnoreBatteryOptimizations(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.getPackageName()));
            context.startActivity(intent);
        } catch (Throwable e) {
            try {
                context.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignore) {
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            org.telegram.messenger.ApplicationLoader.postInitApplication(); // started after boot: bring the accounts up
        } catch (Throwable ignore) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!needed()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        boolean ai = AiSettings.isMasterOn();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) { // always: updates the channel's name
            NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.conuse_ai_service_channel), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, LaunchActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(getString(ai ? R.string.conuse_ai_service_title : R.string.conuse_keepalive_title))
                .setContentText(getString(ai ? R.string.conuse_ai_service_text : R.string.conuse_keepalive_text))
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pi)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, n);
            }
        } catch (Throwable e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

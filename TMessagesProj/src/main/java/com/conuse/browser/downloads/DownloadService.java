/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.text.format.Formatter;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

/** Keeps downloads running in the background and shows their progress with Pause / Resume / Cancel. */
public class DownloadService extends Service {

    private static final String CHANNEL = "conuse_downloads";
    private static final int ID = 7403;
    private static final String PAUSE = "com.conuse.downloads.PAUSE";
    private static final String RESUME = "com.conuse.downloads.RESUME";
    private static final String CANCEL = "com.conuse.downloads.CANCEL";
    private static final String EXTRA_ID = "id";

    private static DownloadService running;

    static void update() {
        AndroidUtilities.runOnUIThread(() -> {
            if (running != null) {
                running.show();
            } else if (Downloads.busy()) {
                Context c = ApplicationLoader.applicationContext;
                try {
                    Intent i = new Intent(c, DownloadService.class);
                    if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
                    else c.startService(i);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        });
    }

    private static int noteId(long id) {
        return (int) (id % 1_000_000_000L);
    }

    /** One notification when a download ends. */
    static void announce(DownloadItem d) {
        Context c = ApplicationLoader.applicationContext;
        Notification.Builder b = builder(c)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(d.state == DownloadItem.DONE ? "Download finished" : "Download failed")
                .setContentText(d.name)
                .setAutoCancel(true)
                .setContentIntent(open(c));
        if (d.state == DownloadItem.FAILED) {
            b.addAction(action(c, "Retry", RESUME, d.id));
        }
        notify(c, noteId(d.id), b);
    }

    private static void notify(Context c, int id, Notification.Builder b) {
        try {
            channel(c).notify(id, b.build());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static NotificationManager channel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW));
        }
        return nm;
    }

    private static Notification.Builder builder(Context c) {
        channel(c);
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
    }

    private static PendingIntent open(Context c) {
        Intent i = new Intent(c, com.conuse.browser.ui.DownloadsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 2, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Action action(Context c, String title, String action, long id) {
        Intent i = new Intent(c, DownloadService.class).setAction(action).putExtra(EXTRA_ID, id);
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        int request = (action + id).hashCode();
        PendingIntent p = Build.VERSION.SDK_INT >= 26 ? PendingIntent.getForegroundService(c, request, i, flags)
                : PendingIntent.getService(c, request, i, flags);
        return new Notification.Action.Builder(null, title, p).build();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = this;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        running = this;
        String action = intent == null ? null : intent.getAction();
        long id = intent == null ? 0 : intent.getLongExtra(EXTRA_ID, 0);
        // a started foreground service has to show its notification before anything else
        foreground(builder(this).setSmallIcon(R.drawable.notification).setContentTitle("Downloads").build());
        if (PAUSE.equals(action)) {
            if (id == 0) {
                Downloads.pauseAll();
            } else {
                Downloads.pause(id);
                DownloadItem d = Downloads.get(id);
                if (d != null) {
                    AndroidUtilities.runOnUIThread(() -> DownloadService.notify(this, noteId(id), builder(this)
                            .setSmallIcon(R.drawable.notification)
                            .setContentTitle("Download paused")
                            .setContentText(d.name)
                            .setContentIntent(open(this))
                            .addAction(action(this, "Resume", RESUME, id))
                            .addAction(action(this, "Cancel", CANCEL, id))), 200);
                }
            }
        } else if (RESUME.equals(action)) {
            channel(this).cancel(noteId(id));
            Downloads.resume(id);
        } else if (CANCEL.equals(action)) {
            channel(this).cancel(noteId(id));
            Downloads.remove(id, false);
        }
        show();
        return START_NOT_STICKY;
    }

    private void foreground(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(ID, n);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void show() {
        int count = 0;
        long got = 0, total = 0, speed = 0, only = 0;
        boolean known = true;
        String name = "";
        for (DownloadItem d : Downloads.list()) {
            if (d.state != DownloadItem.RUNNING && d.state != DownloadItem.QUEUED) continue;
            count++;
            name = d.name;
            only = d.id;
            got += d.received();
            speed += d.speed;
            if (d.total() > 0) total += d.total();
            else known = false;
        }
        if (count == 0) {
            running = null;
            stopForeground(true);
            stopSelf();
            return;
        }
        int percent = known && total > 0 ? (int) Math.min(100, got * 100 / total) : 0;
        Notification.Builder b = builder(this)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(count == 1 ? name : count + " downloads")
                .setContentText((known && total > 0 ? percent + "% · " : "") + Formatter.formatShortFileSize(this, speed) + "/s")
                .setProgress(100, percent, !known || total <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open(this));
        if (count == 1) {
            b.addAction(action(this, "Pause", PAUSE, only));
            b.addAction(action(this, "Cancel", CANCEL, only));
        } else {
            b.addAction(action(this, "Pause all", PAUSE, 0));
        }
        foreground(b.build());
    }

    /** Android 15 limits how long data-sync services may run per day. */
    @Override
    public void onTimeout(int startId, int fgsType) {
        Downloads.pauseAll();
        running = null;
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

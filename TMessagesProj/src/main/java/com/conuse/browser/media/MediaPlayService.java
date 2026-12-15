/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.media;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

/**
 * Foreground service while a web page plays: keeps audio going with the screen off or another app in
 * front, and shows the media notification and lock-screen controls. State comes from {@link MediaCenter}.
 */
public class MediaPlayService extends Service {

    public static final String PLAY = "com.conuse.media.PLAY", PAUSE = "com.conuse.media.PAUSE", BACK = "com.conuse.media.BACK",
            FORWARD = "com.conuse.media.FORWARD", NEXT = "com.conuse.media.NEXT", STOP = "com.conuse.media.STOP",
            EXTEND_5 = "com.conuse.focus.EXTEND_5", EXTEND_15 = "com.conuse.focus.EXTEND_15", CLOSE = "com.conuse.focus.CLOSE";

    private static final String CHANNEL = "conuse_web_media";
    private static final int ID = 7401;

    private static MediaPlayService running;
    private MediaSession session;

    static void update(Context c) {
        if (running != null) {
            running.show();
        } else if (MediaCenter.get().playing) {
            try {
                Intent i = new Intent(c, MediaPlayService.class);
                if (Build.VERSION.SDK_INT >= 26) {
                    c.startForegroundService(i);
                } else {
                    c.startService(i);
                }
            } catch (Exception e) {
                FileLog.e(e); // not allowed from the background; the next play in the foreground starts it
            }
        }
    }

    static void stop(Context c) {
        if (running != null) {
            running.stopForeground(true);
            running.stopSelf();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = this;
        session = new MediaSession(this, "ConuseBrowser");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                MediaCenter.get().play();
            }

            @Override
            public void onPause() {
                MediaLog.add("system media session: pause");
                MediaCenter.get().pause();
            }

            @Override
            public void onSeekTo(long pos) {
                MediaCenter.get().seekTo(pos / 1000.0);
            }

            @Override
            public void onSkipToNext() {
                MediaCenter.get().next();
            }

            @Override
            public void onRewind() {
                MediaCenter.get().seekBy(-10);
            }

            @Override
            public void onFastForward() {
                MediaCenter.get().seekBy(10);
            }

            @Override
            public void onStop() {
                MediaLog.add("system media session: stop");
                MediaCenter.get().stop();
            }
        });
        session.setActive(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        show();
        if (MediaCenter.get().media == null && AudioOnlyPlayer.current() == null) {
            stopForeground(true);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Android also removes the browser's task by itself (it is hidden from Recents) when another
        // app opens: that is not the user stopping playback. Only stop when background play is off.
        MediaLog.add("task removed, background play=" + com.conuse.browser.BrowserStore.backgroundPlay());
        if (!com.conuse.browser.BrowserStore.backgroundPlay()) {
            MediaCenter.get().stop();
        }
    }

    @Override
    public void onDestroy() {
        running = null;
        session.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private PendingIntent button(String action) {
        Intent i = new Intent(this, MediaActionReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(this, action.hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action action(int icon, String label, String what) {
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), label, button(what)).build();
    }

    private void show() {
        MediaCenter c = MediaCenter.get();
        String title = c.title.isEmpty() ? "Playing in Conuse" : c.title;

        MediaMetadata.Builder md = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, c.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, c.duration > 0 ? (long) (c.duration * 1000) : -1);
        if (c.artwork != null) {
            md.putBitmap(MediaMetadata.METADATA_KEY_ART, c.artwork);
        }
        session.setMetadata(md.build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_REWIND
                        | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_STOP)
                .setState(c.playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        (long) (c.currentPosition() * 1000), c.playing ? (float) c.rate : 0f)
                .build());

        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Browser media", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, com.conuse.browser.ui.BrowserHostActivity.class).setAction(com.conuse.ui.AppTabs.ACTION_SWITCH);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.notification)
                .setContentTitle(title)
                .setContentText(c.audioOnlyLabel() != null ? c.audioOnlyLabel() : c.artist)
                .setLargeIcon(c.artwork)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(c.playing)
                .setShowWhen(false)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setDeleteIntent(button(STOP))
                .addAction(action(android.R.drawable.ic_media_rew, "Back 10 s", BACK))
                .addAction(c.playing ? action(android.R.drawable.ic_media_pause, "Pause", PAUSE) : action(android.R.drawable.ic_media_play, "Play", PLAY))
                .addAction(action(android.R.drawable.ic_media_ff, "Forward 10 s", FORWARD))
                .addAction(action(android.R.drawable.ic_media_next, "Next", NEXT))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(ID, b.build());
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}

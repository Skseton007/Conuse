/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.media;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.FocusClock;
import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.engine.gecko.GeckoEngine;

import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.MediaSession;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Everything about the browser's playing media that must live without a screen: which tab plays (for
 * the media notification and lock screen, see {@link MediaPlayService}), the sleep timer and the daily
 * focus time. All calls on the main thread.
 */
public final class MediaCenter implements MediaSession.Delegate {

    public static final String FOCUS_CHANNEL = "conuse_focus_time";
    static final int FOCUS_NOTIFICATION = 7402;

    public interface Screen {
        /** Focus time is used up while the browser is on screen. */
        void onFocusTimeOver();

        /** Close the browser (focus time "Close"). */
        void closeBrowser();
    }

    private static MediaCenter instance;

    public static MediaCenter get() {
        if (instance == null) {
            instance = new MediaCenter();
        }
        return instance;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());

    // ---- current media ----
    MediaSession media;
    GeckoSession owner;
    boolean playing;
    String title = "";
    String artist = "";
    Bitmap artwork;
    double duration, position, rate = 1;
    long positionAt;
    long features;

    // ---- sleep timer ----
    private long sleepAt; // elapsedRealtime, 0 = off
    private boolean sleepAtEnd;
    private GeckoEngine sleepEngine;

    // ---- focus time ----
    private final FocusClock clock = new FocusClock();
    private Screen screen;
    private boolean browserVisible;
    private boolean ticking;
    private boolean overShown;
    private long lastTick;

    private MediaCenter() {
        SharedPreferences p = prefs();
        clock.day = p.getString("day", "");
        clock.usedSeconds = p.getLong("used", 0);
        clock.extraSeconds = p.getLong("extra", 0);
    }

    private static Context app() {
        return ApplicationLoader.applicationContext;
    }

    private static SharedPreferences prefs() {
        return app().getSharedPreferences("conuse_browser_focus", Context.MODE_PRIVATE);
    }

    public boolean isPlaying() {
        return playing;
    }

    /** Whether this tab's session is the one playing now (update Phase 11: never paused or put to sleep). */
    public boolean isPlayingIn(GeckoSession s) {
        return s != null && s == owner && playing;
    }

    // ---- real audio only (update Phase 9.3): the app's own sound-only player stands in for the page ----

    private static AudioOnlyPlayer ao() {
        return AudioOnlyPlayer.current();
    }

    /** Called by {@link AudioOnlyPlayer} when it starts, stops, plays or pauses. */
    void onAudioOnlyState() {
        AudioOnlyPlayer a = ao();
        if (a != null) {
            playing = a.isPlaying();
            double d = a.durationSeconds();
            if (d > 0) duration = d;
            position = a.positionSeconds();
            positionAt = SystemClock.elapsedRealtime();
            if (playing) tickSoon();
        }
        MediaPlayService.update(app());
    }

    /** Text for the media notification while sound-only playback runs, else null. */
    String audioOnlyLabel() {
        AudioOnlyPlayer a = ao();
        if (a != null && a.isMini()) return "Popup player";
        return a == null ? null : "Audio only: saving data" + (a.kbps.isEmpty() ? "" : " (" + a.kbps + " kbps)");
    }

    // ---- Gecko media session ----

    @Override
    public void onActivated(GeckoSession session, MediaSession m) {
        if (!playing) {
            media = m;
            owner = session;
        }
    }

    @Override
    public void onDeactivated(GeckoSession session, MediaSession m) {
        if (session == owner) {
            if (ao() != null && ao().isMini()) {
                media = null; // the page left the video (feed); the mini player keeps the notification
                return;
            }
            release();
        }
    }

    @Override
    public void onPlay(GeckoSession session, MediaSession m) {
        if (ao() != null && ao().isMini()) {
            // a video started on a page while the mini player runs: the new video replaces it
            MediaLog.add("page video started, mini player closes");
            AudioOnlyPlayer.stopCurrent(false);
        }
        if (ao() != null) {
            if (session == owner) {
                return; // the held page video; sound comes from the app's player
            }
            ao().pause(); // one tab plays at a time
        }
        if (owner != session) {
            if (playing && media != null) {
                media.pause(); // one tab plays at a time
            }
            title = "";
            artist = "";
            artwork = null;
            duration = position = 0;
        }
        owner = session;
        media = m;
        playing = true;
        positionAt = SystemClock.elapsedRealtime();
        MediaPlayService.update(app());
        tickSoon();
        com.conuse.browser.ui.QuietTabs.onMediaChanged();
    }

    @Override
    public void onPause(GeckoSession session, MediaSession m) {
        MediaLog.add("gecko onPause owner=" + (session == owner) + " ao=" + (ao() != null));
        if (session == owner && ao() == null) {
            playing = false;
            MediaPlayService.update(app());
            com.conuse.browser.ui.QuietTabs.onMediaChanged();
        }
    }

    @Override
    public void onStop(GeckoSession session, MediaSession m) {
        onPause(session, m);
    }

    @Override
    public void onMetadata(GeckoSession session, MediaSession m, MediaSession.Metadata meta) {
        if (session != owner && owner != null && playing) {
            return;
        }
        title = meta.title == null ? "" : meta.title;
        artist = meta.artist == null ? "" : meta.artist;
        if (meta.artwork != null) {
            meta.artwork.getBitmap(256).accept(b -> {
                artwork = b;
                MediaPlayService.update(app());
            }, e -> {
            });
        }
        MediaPlayService.update(app());
    }

    @Override
    public void onFeatures(GeckoSession session, MediaSession m, long f) {
        if (session == owner) {
            features = f;
        }
    }

    @Override
    public void onPositionState(GeckoSession session, MediaSession m, MediaSession.PositionState s) {
        if (session == owner) {
            duration = s.duration;
            position = s.position;
            rate = s.playbackRate;
            positionAt = SystemClock.elapsedRealtime();
            MediaPlayService.update(app());
        }
    }

    /** The tab was closed. */
    public void onSessionClosed(GeckoSession session) {
        if (session == owner) {
            release();
        }
        if (sleepEngine != null && sleepEngine.session() == session) {
            cancelSleep();
        }
    }

    /** The mini player was closed (or replaced): nothing plays now, so the media notification goes too. */
    void onMiniClosed() {
        media = null;
        owner = null;
        playing = false;
        MediaPlayService.stop(app());
    }

    private void release() {
        media = null;
        owner = null;
        playing = false;
        MediaPlayService.stop(app());
    }

    public void play() {
        if (ao() != null) {
            if (!isFocusOver()) ao().play();
            return;
        }
        if (media != null && !isFocusOver()) {
            media.play();
        }
    }

    public void pause() {
        MediaLog.add("MediaCenter.pause ao=" + (ao() != null));
        if (ao() != null) {
            ao().pause();
            return;
        }
        // say first that this pause is wanted, so the page's watchdog does not start the video again
        GeckoEngine e = GeckoEngine.forSession(owner);
        if (e != null) {
            e.videoCommand("userpause");
        }
        if (media != null) {
            media.pause();
        }
        // the page's own pause is held back while the browser is hidden: pause the video directly too
        if (e != null) {
            e.videoCommand("pause");
        }
    }

    /** Stops playback and removes the notification. */
    public void stop() {
        pause();
        playing = false;
        MediaPlayService.stop(app());
    }

    /** Position of what plays now (page video or the app's player), seconds. */
    public double positionSeconds() {
        return currentPosition();
    }

    double currentPosition() {
        if (ao() != null) {
            return ao().positionSeconds();
        }
        double p = position + (playing ? (SystemClock.elapsedRealtime() - positionAt) / 1000.0 * rate : 0);
        return duration > 0 ? Math.min(p, duration) : p;
    }

    void seekBy(int seconds) {
        seekTo(currentPosition() + seconds);
    }

    void seekTo(double seconds) {
        if (ao() != null) {
            ao().seekTo(seconds);
            position = seconds;
            positionAt = SystemClock.elapsedRealtime();
            return;
        }
        if (media != null) {
            double s = Math.max(0, duration > 0 ? Math.min(seconds, duration) : seconds);
            media.seekTo(s, false);
            position = s;
            positionAt = SystemClock.elapsedRealtime();
        }
    }

    void next() {
        if (media != null) {
            media.nextTrack();
        }
    }

    // ---- sleep timer ----

    public void sleepAfter(int minutes) {
        cancelSleep();
        sleepAt = SystemClock.elapsedRealtime() + minutes * 60_000L;
        tickSoon();
    }

    public void sleepAtEndOfVideo(GeckoEngine engine) {
        cancelSleep();
        sleepAtEnd = true;
        sleepEngine = engine;
        engine.setStopAtEnd(true);
    }

    public void cancelSleep() {
        sleepAt = 0;
        if (sleepAtEnd && sleepEngine != null) {
            sleepEngine.setStopAtEnd(false);
        }
        sleepAtEnd = false;
        sleepEngine = null;
    }

    public void onVideoEnded(BrowserEngine engine) {
        if (engine == sleepEngine) {
            sleepAtEnd = false;
            sleepEngine = null;
        }
    }

    /** "Off", "End of video" or "12 min left". */
    public String sleepLabel() {
        if (sleepAtEnd) {
            return "At end of video";
        }
        if (sleepAt == 0) {
            return "Off";
        }
        return Math.max(1, (sleepAt - SystemClock.elapsedRealtime() + 59_999) / 60_000) + " min left";
    }

    // ---- focus time ----

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public void setBrowserVisible(boolean visible, Screen s) {
        if (ticking) {
            tick(); // count what passed with the old visibility
        }
        browserVisible = visible;
        screen = visible ? s : screen;
        if (visible) {
            overShown = false;
            tickSoon();
            if (isFocusOver()) {
                handler.post(this::timeOver);
            }
        }
    }

    public boolean isFocusOver() {
        clock.roll(today());
        return clock.isOver(BrowserStore.focusLimitMinutes());
    }

    public long usedMinutesToday() {
        clock.roll(today());
        return clock.usedSeconds / 60;
    }

    public void extendFocus(int minutes) {
        clock.roll(today());
        clock.extend(minutes, BrowserStore.focusLimitMinutes());
        overShown = false;
        save();
        NotificationManager nm = (NotificationManager) app().getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(FOCUS_NOTIFICATION);
        }
        tickSoon();
    }

    public void closeForToday() {
        stop();
        NotificationManager nm = (NotificationManager) app().getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(FOCUS_NOTIFICATION);
        }
        if (screen != null) {
            screen.closeBrowser();
        }
    }

    private void save() {
        prefs().edit().putString("day", clock.day).putLong("used", clock.usedSeconds).putLong("extra", clock.extraSeconds).apply();
    }

    // ---- one-second ticker, only while there is something to count ----

    private final Runnable ticker = this::tick;

    private void tickSoon() {
        if (!ticking) {
            ticking = true;
            lastTick = SystemClock.elapsedRealtime();
            handler.postDelayed(ticker, 1000);
        }
    }

    private void tick() {
        handler.removeCallbacks(ticker);
        long now = SystemClock.elapsedRealtime();
        long seconds = (now - lastTick) / 1000;
        lastTick += seconds * 1000;
        int limit = BrowserStore.focusLimitMinutes();
        if (seconds > 0 && limit > 0 && (browserVisible || playing)) {
            // a long gap means the process slept, not that the user was browsing
            if (clock.add(today(), Math.min(seconds, 5), limit)) {
                timeOver();
            }
            save();
        }
        if (sleepAt != 0 && now >= sleepAt) {
            sleepAt = 0;
            pause();
        }
        if (browserVisible || playing || sleepAt != 0) {
            handler.postDelayed(ticker, 1000);
        } else {
            ticking = false;
        }
    }

    private void timeOver() {
        if (!isFocusOver()) {
            return;
        }
        pause();
        if (overShown) {
            return;
        }
        overShown = true;
        notifyTimeOver();
        if (browserVisible && screen != null) {
            screen.onFocusTimeOver();
        }
    }

    private void notifyTimeOver() {
        Context c = app();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(FOCUS_CHANNEL, "Focus time", NotificationManager.IMPORTANCE_HIGH));
        }
        Intent open = new Intent(c, com.conuse.browser.ui.BrowserHostActivity.class).setAction(com.conuse.ui.AppTabs.ACTION_SWITCH);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, FOCUS_CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.notification)
                .setContentTitle("Your time is over")
                .setContentText("Today's browser and video time is used up.")
                .setContentIntent(PendingIntent.getActivity(c, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .addAction(action(c, "+5 min", MediaPlayService.EXTEND_5))
                .addAction(action(c, "+15 min", MediaPlayService.EXTEND_15))
                .addAction(action(c, "Close", MediaPlayService.CLOSE));
        try {
            nm.notify(FOCUS_NOTIFICATION, b.build());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static Notification.Action action(Context c, String label, String what) {
        Intent i = new Intent(c, MediaActionReceiver.class).setAction(what);
        return new Notification.Action.Builder(null, label,
                PendingIntent.getBroadcast(c, what.hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build();
    }
}

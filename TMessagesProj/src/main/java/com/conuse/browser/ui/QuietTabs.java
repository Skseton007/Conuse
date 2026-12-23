/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.os.SystemClock;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;

import org.telegram.messenger.AndroidUtilities;

/**
 * "Save data with quiet tabs" (update Phase 11).
 *
 * While the browser is not on screen (Telegram section, another app) every tab is made inactive:
 * GeckoView throttles its timers, stops painting and animation frames, so polling and auto-refresh
 * nearly stop. In the browser only the visible tab is active. Never quieted: a tab playing sound or
 * video (also background play and audio only), the popup player's tab, sites on the never-sleep list.
 * Downloads run in the app's own download engine, not in a tab, so they are never affected.
 *
 * A background tab idle longer than the set time (default 30 min) is put to sleep: its page is
 * unloaded and comes back (history, scroll position and form data where Gecko keeps them) when the
 * tab is opened. The visible/current tab, busy tabs and never-sleep sites never sleep.
 *
 * With Conuse off the screen (2026-12-23, owner's rule) every tab that plays nothing is frozen after a minute, the
 * open one after {@link #CURRENT_KEEP_MS}: {@link #freezeIdle()}. A tab with an upload, a payment or a half-filled
 * form is never frozen meanwhile ({@code BrowserEngine.holdsWork}). Paused media keeps its tab for {@link #PAUSED_KEEP_MS}, so the
 * notification's play button still works after a phone call. Private tabs stay: closing them ends their logins.
 *
 * Master switch off = the old behaviour: every tab stays active, nothing sleeps.
 */
public final class QuietTabs {

    private static final long TICK_MS = 60_000;
    private static final long PAUSED_KEEP_MS = 5 * 60_000;

    private static final long CURRENT_KEEP_MS = 10 * 60_000;
    private static final long WORK_CHECK_MS = 5 * 60_000;

    private static boolean browserVisible;
    private static long hiddenAt;
    private static boolean ticking;
    private static Tabs.Tab lastCurrent;

    private QuietTabs() {
    }

    static void setBrowserVisible(boolean visible) {
        browserVisible = visible;
        if (!visible) {
            hiddenAt = SystemClock.elapsedRealtime();
        }
        for (Tabs.Tab t : Tabs.list) {
            t.engine.setPageHidden(!visible); // background play: the page can't pause its video now
        }
        if (lastCurrent != null) { // also when hidden: its idle time starts now
            lastCurrent.lastActive = SystemClock.elapsedRealtime();
        }
        apply();
        startTicking();
    }

    /** Media started or stopped in some tab: re-check which tabs may be quiet (battery, 2026-12-10). */
    public static void onMediaChanged() {
        AndroidUtilities.runOnUIThread(() -> {
            long now = SystemClock.elapsedRealtime();
            for (Tabs.Tab t : Tabs.list) {
                boolean playing = t.engine.isPlayingSound();
                if (t.wasPlaying && !playing) {
                    t.soundEnded = now;
                }
                t.wasPlaying = playing;
            }
            apply();
            startTicking();
            com.conuse.battery.BackgroundClean.later();
        });
    }

    /**
     * Conuse is off the screen: unloads every tab that plays nothing.
     *
     * @return milliseconds until a paused tab may be frozen too, 0 = nothing left to do
     */
    public static long freezeIdle() {
        if (browserVisible || !BrowserStore.quietTabs()) {
            return 0;
        }
        BrowserStore.dropYouTubeNeverSleepOnce();
        long now = SystemClock.elapsedRealtime();
        long again = 0;
        for (Tabs.Tab t : Tabs.list) {
            if (t.newTabPage || t.engine.isSleeping() || t.incognito() || excluded(t) || t.engine.isPlayingSound()) {
                continue; // when a playing tab stops, onMediaChanged asks again
            }
            long left = t.soundEnded == 0 ? 0 : t.soundEnded + PAUSED_KEEP_MS - now;
            if (t == Tabs.current()) {
                left = Math.max(left, hiddenAt + CURRENT_KEEP_MS - now);
            }
            if (t.engine.holdsWork()) {
                left = Math.max(left, WORK_CHECK_MS);
            }
            if (left > 0) {
                again = again == 0 ? left : Math.min(again, left);
                continue;
            }
            t.lastTitle = t.title();
            t.engine.freeze();
        }
        return again;
    }

    /** A tab became the current one. */
    static void onSelected(Tabs.Tab t) {
        long now = SystemClock.elapsedRealtime();
        if (lastCurrent != null && lastCurrent != t) {
            lastCurrent.lastActive = now;
        }
        lastCurrent = t;
        if (t != null) {
            t.lastActive = now;
        }
        apply();
        startTicking();
    }

    private static boolean excluded(Tabs.Tab t) {
        return !t.newTabPage && BrowserStore.neverSleeps(UrlInput.host(t.engine.url()));
    }

    /** Makes every tab active or quiet by the rules above. */
    static void apply() {
        boolean on = BrowserStore.quietTabs();
        Tabs.Tab cur = Tabs.current();
        StringBuilder awake = new StringBuilder();
        for (Tabs.Tab t : Tabs.list) {
            boolean shown = browserVisible && t == cur;
            // battery (2026-12-10): with the browser hidden, a muted moving preview (YouTube feed) kept the
            // tab awake at full speed (148 s CPU in 30 min measured); only tabs playing sound stay awake then
            boolean busy = browserVisible ? t.engine.isBusy() : t.engine.isPlayingSound();
            // "never sleep" sites are never unloaded; they used to stay fully awake too, also with the browser
            // hidden: YouTube (on that list) kept Gecko asking for every screen frame (~10 % CPU, measured)
            boolean keep = !on || shown || busy || (browserVisible && excluded(t));
            t.engine.setQuiet(!keep);
            if (keep) {
                awake.append(shown ? 'S' : busy ? 'B' : excluded(t) ? 'X' : 'O');
            }
        }
        com.conuse.browser.media.MediaLog.add("quiet tabs: visible=" + browserVisible + " tabs=" + Tabs.list.size() + " awake=" + awake);
    }

    private static void startTicking() {
        if (ticking) {
            return;
        }
        ticking = true;
        AndroidUtilities.runOnUIThread(QuietTabs::tick, TICK_MS);
    }

    private static void tick() {
        boolean again = true;
        try {
            check();
            again = needsTicking();
        } finally {
            if (again) {
                AndroidUtilities.runOnUIThread(QuietTabs::tick, TICK_MS);
            } else {
                ticking = false; // Conuse battery: nothing to watch; setBrowserVisible/onSelected start it again
            }
        }
    }

    /**
     * The minute timer is needed only while a tab may still fall asleep (sleep time set, a background tab
     * awake) or a busy tab (media) must become quiet once it stops. It used to run every minute forever.
     */
    private static boolean needsTicking() {
        if (!BrowserStore.quietTabs()) {
            return false;
        }
        boolean canSleep = BrowserStore.sleepAfterMinutes() > 0;
        Tabs.Tab cur = Tabs.current();
        for (Tabs.Tab t : Tabs.list) {
            if (t.engine.isBusy()) {
                return true;
            }
            if (canSleep && (t != cur || !browserVisible) && !t.newTabPage && !t.engine.isSleeping()) {
                return true;
            }
        }
        return false;
    }

    /** Puts idle background tabs to sleep; busy or excluded tabs count as used. */
    static void check() {
        long now = SystemClock.elapsedRealtime();
        Tabs.Tab cur = Tabs.current();
        boolean on = BrowserStore.quietTabs();
        long limit = BrowserStore.sleepAfterMinutes() * 60_000L;
        for (Tabs.Tab t : Tabs.list) {
            if (t == cur && browserVisible || t.engine.isBusy() || excluded(t)) {
                t.lastActive = now; // the tab on screen is never put to sleep
                continue;
            }
            if (on && limit > 0 && !t.newTabPage && !t.engine.isSleeping() && now - t.lastActive >= limit && t.engine.canSleep()) {
                t.lastTitle = t.title();
                t.engine.sleep();
            }
        }
        apply(); // a tab whose video stopped becomes quiet now
    }
}

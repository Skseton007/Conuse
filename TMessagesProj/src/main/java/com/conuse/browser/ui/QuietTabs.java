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
 * Master switch off = the old behaviour: every tab stays active, nothing sleeps.
 */
public final class QuietTabs {

    private static final long TICK_MS = 60_000;

    private static boolean browserVisible;
    private static boolean ticking;
    private static Tabs.Tab lastCurrent;

    private QuietTabs() {
    }

    static void setBrowserVisible(boolean visible) {
        browserVisible = visible;
        for (Tabs.Tab t : Tabs.list) {
            t.engine.setPageHidden(!visible); // background play: the page can't pause its video now
        }
        if (visible && lastCurrent != null) {
            lastCurrent.lastActive = SystemClock.elapsedRealtime();
        }
        apply();
        startTicking();
    }

    /** Media started or stopped in some tab: re-check which tabs may be quiet (battery, 2026-12-10). */
    public static void onMediaChanged() {
        AndroidUtilities.runOnUIThread(() -> {
            apply();
            startTicking();
        });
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
            if (canSleep && t != cur && !t.newTabPage && !t.engine.isSleeping()) {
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
            if (t == cur || t.engine.isBusy() || excluded(t)) {
                t.lastActive = now; // the current tab is never put to sleep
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

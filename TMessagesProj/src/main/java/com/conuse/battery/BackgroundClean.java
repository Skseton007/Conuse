/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.battery;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.utils.Choreographer60FpsContent;
import org.telegram.messenger.voip.VoIPService;
import org.telegram.ui.PhotoViewer;
import org.telegram.utils.pip.PipCoordinator;

/**
 * Gives memory back after the last Conuse screen was closed (2026-12-23).
 *
 * The keep-alive service makes Android treat Conuse as an app in use, so Android's own clean-up for
 * background apps hardly ran and picture caches stayed full. (The 2 GB measured on the owner's phone were
 * mostly closed main screens that {@code FragmentContextView} kept alive; that is fixed there.)
 *
 * One clean-up, {@link #DELAY_MS} after the last screen went away. Nothing runs while a screen is open, and
 * nothing repeats in the background. Pictures still in use (popup video, call window) are not touched: the
 * cache only drops its own copies.
 */
public final class BackgroundClean implements Application.ActivityLifecycleCallbacks {

    /** Long enough that a short look at another app does not empty the cache. */
    private static final long DELAY_MS = 60_000;

    private static BackgroundClean instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable clean = this::clean;
    private int started;

    private BackgroundClean() {
    }

    /** Called once from ApplicationLoader (main process only). */
    public static void install(Application app) {
        if (instance == null) {
            instance = new BackgroundClean();
            app.registerActivityLifecycleCallbacks(instance);
        }
    }

    /**
     * True while nothing of Conuse can be seen: no screen, no call, no floating video. Animations wait then
     * ({@link Choreographer60FpsContent}); a text cursor in a chat left open with Home kept them running.
     */
    public static boolean isHidden() {
        BackgroundClean b = instance;
        return b != null && b.started == 0 && VoIPService.getSharedInstance() == null
                && PhotoViewer.getPipInstance() == null && PipCoordinator.getInstance().findFloating() == null;
    }

    /** Something ended while Conuse is off the screen (a background video): look again in a minute. */
    public static void later() {
        BackgroundClean b = instance;
        if (b != null && b.started == 0) {
            b.main.removeCallbacks(b.clean);
            b.main.postDelayed(b.clean, DELAY_MS);
        }
    }

    private void clean() {
        if (started > 0) {
            return;
        }
        try {
            long again = com.conuse.browser.ui.QuietTabs.freezeIdle();
            if (again > 0) {
                main.postDelayed(clean, again + 1_000);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        try {
            ImageLoader.getInstance().clearMemory();
        } catch (Throwable e) {
            FileLog.e(e);
        }
        Thread t = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            // the first pass finds the closed screens, finalizers release their native parts, the second frees them
            Runtime.getRuntime().gc();
            System.runFinalization();
            Runtime.getRuntime().gc();
        }, "conuse-clean");
        t.start();
    }

    @Override
    public void onActivityStarted(Activity activity) {
        started++;
        main.removeCallbacks(clean);
        if (started == 1) {
            Choreographer60FpsContent.getInstance().onAppVisible();
        }
    }

    @Override
    public void onActivityStopped(Activity activity) {
        if (started > 0) {
            started--;
        }
        if (started == 0) {
            main.removeCallbacks(clean);
            main.postDelayed(clean, DELAY_MS);
        }
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle state) {
    }

    @Override
    public void onActivityResumed(Activity activity) {
        ListRest.wake();
    }

    @Override
    public void onActivityPaused(Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle state) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
    }
}

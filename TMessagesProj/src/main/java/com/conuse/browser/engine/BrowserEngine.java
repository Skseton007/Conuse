/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.view.View;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.data.Profiles;

import java.io.InputStream;

/**
 * What the browser needs from a web engine. One instance = one tab. Two implementations:
 * {@code GeckoEngine} (Firefox GeckoView, Android 8+, the default) and {@link WebViewEngine}
 * (Android WebView, used below Android 8 or when chosen in settings). Only {@link EngineFactory}
 * decides which one is used, so screens, ad blocking and the YouTube section never depend on it.
 * Optional features have default methods; {@link #supports(int)} tells the UI what to show.
 */
public interface BrowserEngine {

    /** Feature bits for {@link #supports(int)}. */
    int F_EXTENSIONS = 1, F_PDF = 2, F_READER = 4, F_SHIELD_COUNT = 8, F_FIND = 16, F_PASSWORDS = 32, F_PROFILES = 64;

    interface Result<T> {
        void done(T value);
    }

    interface Listener {
        void onPageStarted(BrowserEngine tab, String url);

        void onPageFinished(BrowserEngine tab, String url);

        void onProgress(BrowserEngine tab, int percent);

        void onTitle(BrowserEngine tab, String title);

        /** A file download (not a page). {@code body} is the open response when the engine already has it (may be null). */
        void onDownload(BrowserEngine tab, String url, String userAgent, String contentDisposition, String mimeType, long length);

        /** The page asked for a new window (target=_blank, window.open). */
        void onNewTab(BrowserEngine tab, String url);

        default void onLocation(BrowserEngine tab, String url) {
        }

        default void onNavigationState(BrowserEngine tab) {
        }

        /** Page title and best icon URL (for favourites and home-screen shortcuts). */
        default void onMeta(BrowserEngine tab, String title, String iconUrl) {
        }

        /** Number of blocked trackers/ads on the current page changed. */
        default void onBlocked(BrowserEngine tab, int count) {
        }

        /** The page got or lost a video, or it started/stopped. */
        default void onVideo(BrowserEngine tab) {
        }

        default void onReader(BrowserEngine tab, boolean on, boolean ok) {
        }

        default void onFullScreen(BrowserEngine tab, boolean fullScreen) {
        }

        /** Long-press on a link or image. type: 0 none, 1 image, 2 video, 3 audio. */
        default void onContextMenu(BrowserEngine tab, String linkUrl, String srcUrl, int type, String linkText) {
        }

        /** window.close() from the page. */
        default void onCloseRequest(BrowserEngine tab) {
        }

        default void onSecurity(BrowserEngine tab, boolean secure) {
        }

        /** A web extension wants a tab opened (options page, popup). Returns the new tab. */
        default BrowserEngine onExtensionTab(BrowserEngine tab, String url) {
            return null;
        }

        /** A page or extension crashed the content process. */
        default void onCrash(BrowserEngine tab) {
        }
    }

    /** Decides which requests are blocked and what is injected into pages. */
    interface PageRules {
        boolean shouldBlock(String url, String pageUrl);

        /** Script to run as early as possible on every page load (may be null). */
        String documentStartScript(String pageUrl);

        /** Script to run when the page finished and after in-page navigation (may be null). */
        String pageScript(String pageUrl);

        /** CSS kept on the page (may be null). Engines that inject scripts themselves can ignore it. */
        default String pageCss(String pageUrl) {
            return null;
        }
    }

    /** How a tab is created. */
    final class TabOptions {
        public boolean incognito;
        public String profile = Profiles.DEFAULT;
        public boolean desktop;

        public static TabOptions normal() {
            TabOptions o = new TabOptions();
            o.profile = Profiles.current();
            return o;
        }

        public static TabOptions incognito() {
            TabOptions o = normal();
            o.incognito = true;
            return o;
        }
    }

    View view();

    void setListener(Listener listener);

    void setPageRules(PageRules rules);

    /**
     * A script the engine runs before any of the page's own scripts on these origins (e.g.
     * "https://m.youtube.com"). Replaces the previous one; null removes it.
     */
    void setOriginStartScript(String script, java.util.Set<String> origins);

    void loadUrl(String url);

    String url();

    String title();

    int progress();

    boolean canGoBack();

    void goBack();

    boolean canGoForward();

    void goForward();

    // ---- quiet tabs (update Phase 11) ----

    /** Paused in the background (timers, painting throttled) or running normally. */
    default void setQuiet(boolean quiet) {
    }

    /** The browser is not on screen (Telegram section, another app, screen off). */
    default void setPageHidden(boolean hidden) {
    }

    /** Playing sound or video right now (never paused or put to sleep). */
    default boolean isBusy() {
        return false;
    }

    /**
     * Playing SOUND right now (media session playing, or the app's own player). Muted previews (YouTube
     * feed thumbnails that move) don't count: while the browser is hidden only these tabs stay awake.
     */
    default boolean isPlayingSound() {
        return isBusy();
    }

    /** Can this tab's page be unloaded and restored later? */
    default boolean canSleep() {
        return false;
    }

    /** Unloads the page, keeping title, URL and (where the engine can) history, scroll and form data. */
    default void sleep() {
    }

    /** Unloads the page although a silent video may still count as playing (Conuse is off the screen). */
    default void freeze() {
    }

    /** An upload, a payment, a half-filled form: unloading the page now would lose the user's work. */
    default boolean holdsWork() {
        return false;
    }

    /** Shows as a sleeping tab of this page; it loads when the tab is opened. */
    default void sleepAt(String url) {
        loadUrl(url);
    }

    default boolean isSleeping() {
        return false;
    }

    /** Loads a sleeping tab's page again. */
    default void wake() {
    }

    /** This tab's back/forward history: {title, url} per entry, oldest first (update Phase 9.2). */
    default java.util.List<String[]> historyEntries() {
        return new java.util.ArrayList<>();
    }

    /** Index of the current page in {@link #historyEntries()}, -1 if unknown. */
    default int historyIndex() {
        return -1;
    }

    /** Goes to entry {@code index} of {@link #historyEntries()}. */
    default void goToHistory(int index) {
    }

    void reload();

    void stop();

    void onPause();

    void onResume();

    /** Updates the Context used for UI (e.g. dialogs/dropdowns) without leaking a destroyed Activity. */
    default void attachContext(Context context) {
    }

    /** Re-runs page rules (e.g. after returning from settings). */
    default void refreshPageRules() {
    }

    void destroy();

    /** Engine name for the settings screen, e.g. "Android WebView". */
    String engineName();

    default boolean supports(int feature) {
        return false;
    }

    default boolean isIncognito() {
        return false;
    }

    default String profile() {
        return Profiles.DEFAULT;
    }

    default void setDesktopMode(boolean desktop) {
    }

    default boolean isDesktopMode() {
        return false;
    }

    /** Finds text; result = {current, total} (current is 1-based, 0 when nothing found). */
    default void find(String text, boolean backwards, Result<int[]> result) {
        result.done(new int[]{0, 0});
    }

    default void clearFind() {
    }

    /** Screenshot of the visible page (tab thumbnails). May deliver null. */
    default void capture(Result<Bitmap> result) {
        result.done(null);
    }

    /** The page as a PDF stream, or null when not supported. */
    default void savePdf(Result<InputStream> result) {
        result.done(null);
    }

    default void toggleReader() {
    }

    default int blockedCount() {
        return 0;
    }

    /** Shield (tracking protection) on/off for the current site of this tab. */
    default void setShieldForSite(boolean on) {
    }

    default void exitFullScreen() {
    }

    /** Back press handled inside the page (e.g. leaving full screen). */
    default boolean handleBack() {
        return false;
    }

    /** Creates tabs; the only place that knows which engine is used. */
    final class EngineFactory {
        /** Android version from which the Firefox engine is used. */
        public static final int GECKO_MIN_SDK = 26;

        private EngineFactory() {
        }

        /** True when tabs use GeckoView (Android 8+ and not switched to WebView in settings). */
        public static boolean usesGecko() {
            return Build.VERSION.SDK_INT >= GECKO_MIN_SDK && !BrowserStore.forceWebView() && geckoInApk();
        }

        /** Shown in the browser settings. */
        private static Boolean geckoLib;

        /** GeckoView has no build for 32-bit x86, so that APK has no Firefox engine: use WebView there. */
        public static boolean geckoInApk() {
            if (geckoLib == null) {
                ClassLoader cl = EngineFactory.class.getClassLoader();
                geckoLib = cl instanceof dalvik.system.BaseDexClassLoader && ((dalvik.system.BaseDexClassLoader) cl).findLibrary("xul") != null;
            }
            return geckoLib;
        }

        public static String name() {
            return usesGecko() ? "Firefox GeckoView" : "Android WebView";
        }

        public static BrowserEngine create(Context context) {
            return create(context, TabOptions.normal());
        }

        public static BrowserEngine create(Context context, TabOptions options) {
            if (usesGecko()) {
                return new com.conuse.browser.engine.gecko.GeckoEngine(context, options);
            }
            return new WebViewEngine(context);
        }
    }
}

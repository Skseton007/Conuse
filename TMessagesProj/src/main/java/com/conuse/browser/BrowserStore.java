/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.browser.core.UrlInput;
import com.conuse.browser.core.YouTubeScripts;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.List;

/**
 * Browser settings and bookmarks (prefs {@code conuse_browser}, in the backup), history (prefs
 * {@code conuse_browser_history}, not in the backup) and the YouTube switches (prefs
 * {@code conuse_youtube}, in the backup).
 */
public final class BrowserStore {

    public static final String PREFS = "conuse_browser";
    public static final String HISTORY = "conuse_browser_history";
    public static final String YOUTUBE = "conuse_youtube";
    public static final String YOUTUBE_URL = "https://m.youtube.com/";
    private static final int MAX_HISTORY = 500;

    public static final class Entry {
        public String url;
        public String title;
        public long time;

        Entry(String url, String title, long time) {
            this.url = url;
            this.title = title == null ? "" : title;
            this.time = time;
        }

        public String label() {
            return title.isEmpty() ? url : title;
        }
    }

    private BrowserStore() {
    }

    private static SharedPreferences prefs(String name) {
        return ApplicationLoader.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    public static UrlInput.Engine searchEngine() {
        return UrlInput.Engine.parse(prefs(PREFS).getString("search", UrlInput.Engine.DUCKDUCKGO.name()));
    }

    public static void setSearchEngine(UrlInput.Engine e) {
        prefs(PREFS).edit().putString("search", e.name()).apply();
    }

    public static String homePage() {
        return prefs(PREFS).getString("home", "https://duckduckgo.com/");
    }

    public static void setHomePage(String url) {
        prefs(PREFS).edit().putString("home", url).apply();
    }

    public static boolean adBlock() {
        return prefs(PREFS).getBoolean("adblock", true);
    }

    public static void setAdBlock(boolean on) {
        prefs(PREFS).edit().putBoolean("adblock", on).apply();
    }

    public static boolean autoUpdateLists() {
        return prefs(PREFS).getBoolean("lists_auto", true);
    }

    public static void setAutoUpdateLists(boolean on) {
        prefs(PREFS).edit().putBoolean("lists_auto", on).apply();
    }

    // ---- bookmarks / history ----

    private static List<Entry> read(String prefsName, String key) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(prefsName).getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Entry(o.optString("u"), o.optString("t"), o.optLong("d")));
            }
        } catch (JSONException ignore) {
        }
        return out;
    }

    private static void write(String prefsName, String key, List<Entry> list) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : list) {
                a.put(new JSONObject().put("u", e.url).put("t", e.title).put("d", e.time));
            }
        } catch (JSONException ignore) {
        }
        prefs(prefsName).edit().putString(key, a.toString()).apply();
    }

    public static List<Entry> bookmarks() {
        return read(PREFS, "bookmarks");
    }

    public static boolean isBookmarked(String url) {
        for (Entry e : bookmarks()) {
            if (e.url.equals(url)) {
                return true;
            }
        }
        return false;
    }

    /** Adds the page, or removes it when it is already a bookmark. Returns true if now bookmarked. */
    public static boolean toggleBookmark(String url, String title) {
        List<Entry> list = bookmarks();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).url.equals(url)) {
                list.remove(i);
                write(PREFS, "bookmarks", list);
                return false;
            }
        }
        list.add(0, new Entry(url, title, System.currentTimeMillis()));
        write(PREFS, "bookmarks", list);
        return true;
    }

    public static void removeBookmark(String url) {
        List<Entry> list = bookmarks();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).url.equals(url)) {
                list.remove(i);
            }
        }
        write(PREFS, "bookmarks", list);
    }

    public static List<Entry> history() {
        return read(HISTORY, "list");
    }

    public static void addHistory(String url, String title) {
        if (url == null || url.startsWith("about:") || !(url.startsWith("http"))) {
            return;
        }
        List<Entry> list = history();
        if (!list.isEmpty() && list.get(0).url.equals(url)) {
            list.get(0).title = title == null ? list.get(0).title : title;
            list.get(0).time = System.currentTimeMillis();
        } else {
            list.add(0, new Entry(url, title, System.currentTimeMillis()));
        }
        while (list.size() > MAX_HISTORY) {
            list.remove(list.size() - 1);
        }
        write(HISTORY, "list", list);
    }

    public static void clearHistory() {
        prefs(HISTORY).edit().remove("list").apply();
    }

    // ---- YouTube section ----

    /**
     * Features with their own switch (work without the cleaner master switch). Update Phase 9: the
     * four "Show ..." switches in YouTube settings are HOME_FEED, SHORTS, COMMENTS and RELATED.
     */
    public static boolean youTubeOwnSwitch(YouTubeScripts.Feature f) {
        return f == YouTubeScripts.Feature.BLOCK_ADS || f == YouTubeScripts.Feature.HOME_FEED || f == YouTubeScripts.Feature.SHORTS
                || f == YouTubeScripts.Feature.COMMENTS || f == YouTubeScripts.Feature.RELATED;
    }

    /** Whether hiding feature {@code f} is on. Default: only ad blocking; YouTube otherwise looks normal. */
    public static boolean youTubeFeature(YouTubeScripts.Feature f) {
        migrateYouTubeDefaults();
        return prefs(YOUTUBE).getBoolean(f.name(), f == YouTubeScripts.Feature.BLOCK_ADS);
    }

    public static void setYouTubeFeature(YouTubeScripts.Feature f, boolean on) {
        prefs(YOUTUBE).edit().putBoolean(f.name(), on).apply();
    }

    /** The cleaner master switch (Unhook-style hiding of the remaining parts). Default off. */
    public static boolean youTubeEnabled() {
        migrateYouTubeDefaults();
        return prefs(YOUTUBE).getBoolean("enabled", false);
    }

    public static void setYouTubeEnabled(boolean on) {
        prefs(YOUTUBE).edit().putBoolean("enabled", on).apply();
    }

    private static volatile boolean youTubeMigrated;

    /**
     * Update Phase 9: older versions hid the home feed, Shorts, comments, related videos and more by
     * default, which left YouTube's Home blank. Once, go back to a normal YouTube (ads still blocked).
     */
    private static void migrateYouTubeDefaults() {
        if (youTubeMigrated) {
            return;
        }
        youTubeMigrated = true;
        SharedPreferences p = prefs(YOUTUBE);
        if (p.getBoolean("defaults_v2", false)) {
            return;
        }
        SharedPreferences.Editor e = p.edit().putBoolean("defaults_v2", true).remove("enabled");
        for (YouTubeScripts.Feature f : YouTubeScripts.Feature.values()) {
            if (f != YouTubeScripts.Feature.BLOCK_ADS) {
                e.remove(f.name());
            }
        }
        e.apply();
    }

    public static List<YouTubeScripts.Feature> youTubeFeatures() {
        List<YouTubeScripts.Feature> out = new ArrayList<>();
        for (YouTubeScripts.Feature f : YouTubeScripts.Feature.values()) {
            if ((youTubeOwnSwitch(f) || youTubeEnabled()) && youTubeFeature(f)) {
                out.add(f);
            }
        }
        return out;
    }

    // ---- browser settings (GeckoView rebuild) ----

    /** Use Android WebView even where GeckoView works (settings switch, default off). */
    /** Gecko "Fission": every site in its own process. Safer, but much more memory. Read at browser start. */
    public static boolean siteIsolation() {
        return prefs(PREFS).getBoolean("site_isolation", false);
    }

    public static void setSiteIsolation(boolean on) {
        prefs(PREFS).edit().putBoolean("site_isolation", on).apply();
    }

    public static boolean forceWebView() {
        return prefs(PREFS).getBoolean("force_webview", false);
    }

    public static void setForceWebView(boolean on) {
        prefs(PREFS).edit().putBoolean("force_webview", on).apply();
    }

    public static boolean addressBarTop() {
        return prefs(PREFS).getBoolean("bar_top", false);
    }

    public static void setAddressBarTop(boolean on) {
        prefs(PREFS).edit().putBoolean("bar_top", on).apply();
    }

    /** Reopen the last tabs when the browser starts (default off: always a fresh new tab). */
    public static boolean restoreSession() {
        return prefs(PREFS).getBoolean("restore", false);
    }

    public static void setRestoreSession(boolean on) {
        prefs(PREFS).edit().putBoolean("restore", on).apply();
    }

    public static String savedSession() {
        return prefs(HISTORY).getString("session", "[]");
    }

    public static void saveSession(String json) {
        prefs(HISTORY).edit().putString("session", json).apply();
    }

    /** Custom search URL with %s for the query (used when the engine is CUSTOM). */
    public static String customSearch() {
        return prefs(PREFS).getString("search_custom", "");
    }

    public static void setCustomSearch(String template) {
        prefs(PREFS).edit().putString("search_custom", template).apply();
    }

    /** URL for a search with the chosen engine (custom template included). */
    public static String searchUrl(String query) {
        UrlInput.Engine e = searchEngine();
        String custom = customSearch();
        if (e == UrlInput.Engine.CUSTOM && custom.contains("%s")) {
            try {
                return custom.replace("%s", java.net.URLEncoder.encode(query, "UTF-8"));
            } catch (Exception ignore) {
            }
        }
        return UrlInput.search(query, e == UrlInput.Engine.CUSTOM ? UrlInput.Engine.DUCKDUCKGO : e);
    }

    /** What to open for typed text: an address as is, anything else as a search. */
    public static String resolve(String typed) {
        String url = UrlInput.resolve(typed, UrlInput.Engine.DUCKDUCKGO);
        if (url.startsWith(UrlInput.Engine.DUCKDUCKGO.prefix) && !typed.trim().toLowerCase(java.util.Locale.ROOT).startsWith("https://duckduckgo.com")) {
            return searchUrl(typed.trim());
        }
        return url;
    }

    public static boolean searchSuggestions() {
        return prefs(PREFS).getBoolean("suggest", true);
    }

    public static void setSearchSuggestions(boolean on) {
        prefs(PREFS).edit().putBoolean("suggest", on).apply();
    }

    /** Shield (tracking protection + ad blocker) default for all sites. */
    public static boolean shield() {
        return prefs(PREFS).getBoolean("shield", true);
    }

    public static void setShield(boolean on) {
        prefs(PREFS).edit().putBoolean("shield", on).apply();
    }

    public static boolean blockPopups() {
        return prefs(PREFS).getBoolean("popups_block", true);
    }

    public static void setBlockPopups(boolean on) {
        prefs(PREFS).edit().putBoolean("popups_block", on).apply();
    }

    /** Website notification requests are refused without asking (default on). */
    public static boolean blockNotifications() {
        return prefs(PREFS).getBoolean("notif_block", true);
    }

    public static void setBlockNotifications(boolean on) {
        prefs(PREFS).edit().putBoolean("notif_block", on).apply();
    }

    public static boolean rejectCookieBanners() {
        return prefs(PREFS).getBoolean("cookie_banner", true);
    }

    public static void setRejectCookieBanners(boolean on) {
        prefs(PREFS).edit().putBoolean("cookie_banner", on).apply();
    }

    public static boolean savePasswords() {
        return prefs(PREFS).getBoolean("passwords", true);
    }

    public static void setSavePasswords(boolean on) {
        prefs(PREFS).edit().putBoolean("passwords", on).apply();
    }

    public static boolean blockAutoplay() {
        return prefs(PREFS).getBoolean("autoplay_block", false);
    }

    public static void setBlockAutoplay(boolean on) {
        prefs(PREFS).edit().putBoolean("autoplay_block", on).apply();
    }

    /** Bundled extensions already installed once (so a removed one is not reinstalled). */
    public static boolean bundledInstalled(String id) {
        return prefs(PREFS).getBoolean("bundled_" + id, false);
    }

    public static void setBundledInstalled(String id) {
        prefs(PREFS).edit().putBoolean("bundled_" + id, true).apply();
    }

    // ---- quiet tabs and tab sleeping (update Phase 11); in conuse_browser, so part of backups ----

    /** "Save data with quiet tabs": background tabs are paused, idle ones put to sleep. Default on. */
    public static boolean quietTabs() {
        return prefs(PREFS).getBoolean("quiet_tabs", true);
    }

    public static void setQuietTabs(boolean on) {
        prefs(PREFS).edit().putBoolean("quiet_tabs", on).apply();
    }

    /**
     * Idle minutes before a background tab sleeps; 0 = never. Default 30 min (user decision 2026-12-11,
     * replaces "never" of 2026-12-09); applied once to existing installs, later choices are kept.
     * Media, downloads and never-sleep sites never sleep.
     */
    public static int sleepAfterMinutes() {
        android.content.SharedPreferences p = prefs(PREFS);
        if (!p.getBoolean("sleep_default_v3", false)) {
            p.edit().putInt("sleep_after_min", 30).putBoolean("sleep_default_v3", true).apply();
            return 30;
        }
        return Math.max(0, p.getInt("sleep_after_min", 30));
    }

    public static void setSleepAfterMinutes(int minutes) {
        prefs(PREFS).edit().putInt("sleep_after_min", Math.max(0, minutes)).putBoolean("sleep_default_v3", true).apply();
    }

    /** Sites (hosts) that are never paused or put to sleep. */
    public static java.util.TreeSet<String> neverSleepSites() {
        return new java.util.TreeSet<>(prefs(PREFS).getStringSet("never_sleep", new java.util.HashSet<>()));
    }

    public static void setNeverSleep(String host, boolean on) {
        host = normalHost(host);
        if (host.isEmpty()) return;
        java.util.TreeSet<String> set = neverSleepSites();
        if (on) set.add(host); else set.remove(host);
        prefs(PREFS).edit().putStringSet("never_sleep", new java.util.HashSet<>(set)).apply();
    }

    /**
     * Once (2026-12-23, owner's rule "a tab that plays nothing is frozen"): YouTube leaves the never-sleep list,
     * where it was put so that playing videos survive. Playing tabs are safe without it now.
     */
    public static void dropYouTubeNeverSleepOnce() {
        android.content.SharedPreferences p = prefs(PREFS);
        if (p.getBoolean("freeze_v1", false)) return;
        java.util.Set<String> set = neverSleepSites();
        set.removeIf(h -> h.equals("youtube.com") || h.endsWith(".youtube.com"));
        p.edit().putStringSet("never_sleep", new java.util.HashSet<>(set)).putBoolean("freeze_v1", true).apply();
    }

    /** Whether {@code host} (or a parent domain of it) is on the never-sleep list. */
    public static boolean neverSleeps(String host) {
        host = normalHost(host);
        if (host.isEmpty()) return false;
        for (String s : neverSleepSites()) {
            if (host.equals(s) || host.endsWith("." + s)) return true;
        }
        return false;
    }

    private static String normalHost(String host) {
        if (host == null) return "";
        host = host.trim().toLowerCase(java.util.Locale.ROOT);
        int i = host.indexOf("://");
        if (i >= 0) host = host.substring(i + 3);
        int slash = host.indexOf('/');
        if (slash >= 0) host = host.substring(0, slash);
        if (host.startsWith("www.")) host = host.substring(4);
        return host;
    }

    /** Web audio/video keeps playing with the screen off or another app in front. */
    public static boolean backgroundPlay() {
        return prefs(PREFS).getBoolean("background_play", true);
    }

    public static void setBackgroundPlay(boolean on) {
        prefs(PREFS).edit().putBoolean("background_play", on).apply();
    }

    /** Leaving a full-screen video shrinks it into a popup window. */
    public static boolean autoPopup() {
        return prefs(PREFS).getBoolean("auto_popup", true);
    }

    public static void setAutoPopup(boolean on) {
        prefs(PREFS).edit().putBoolean("auto_popup", on).apply();
    }

    /** Daily browser + video limit in minutes; 0 = no limit. */
    /** Connections per download (1-8). */
    public static int downloadConnections() {
        return Math.max(1, Math.min(8, prefs(PREFS).getInt("dl_connections", 6)));
    }

    public static void setDownloadConnections(int n) {
        prefs(PREFS).edit().putInt("dl_connections", n).apply();
    }

    public static int focusLimitMinutes() {
        return prefs(PREFS).getInt("focus_limit", 0);
    }

    public static void setFocusLimitMinutes(int minutes) {
        prefs(PREFS).edit().putInt("focus_limit", minutes).apply();
    }
}

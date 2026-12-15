/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.browser.core.FilterEngine;
import com.conuse.browser.core.ShortVideos;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.core.YouTubeScripts;
import com.conuse.browser.engine.BrowserEngine;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The ad and tracker blocker: Conuse's small built-in list (assets/conuse/filters_basic.txt) plus the
 * standard EasyList and EasyPrivacy lists, downloaded from easylist.to and refreshed weekly. Also the
 * {@link BrowserEngine.PageRules} for every tab: YouTube pages get the distraction remover and are
 * never filtered (Conuse does not remove YouTube's ads).
 */
public final class AdBlocker implements BrowserEngine.PageRules {

    public static final String[][] LISTS = {
            {"EasyList", "https://easylist.to/easylist/easylist.txt", "easylist.txt"},
            {"EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", "easyprivacy.txt"},
    };
    /** Where the YouTube ad script runs before YouTube's own scripts. */
    public static final java.util.Set<String> YOUTUBE_ORIGINS = new java.util.HashSet<>(java.util.Arrays.asList(
            "https://m.youtube.com", "https://www.youtube.com", "https://youtube.com", "https://music.youtube.com"));
    private static final long UPDATE_EVERY_MS = 7L * 24 * 3600_000L;
    private static AdBlocker instance;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile FilterEngine engine = new FilterEngine();
    private volatile boolean loaded;
    private volatile boolean updating;
    private final java.util.concurrent.ConcurrentHashMap<String, String> cssCache = new java.util.concurrent.ConcurrentHashMap<>();

    public static synchronized AdBlocker get() {
        if (instance == null) {
            instance = new AdBlocker();
            instance.reload();
        }
        return instance;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(BrowserStore.PREFS, Context.MODE_PRIVATE);
    }

    static File folder() {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "conuse/filters");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public boolean isLoaded() {
        return loaded;
    }

    public boolean isUpdating() {
        return updating;
    }

    public int networkRules() {
        return engine.networkRuleCount();
    }

    public int cosmeticRules() {
        return engine.cosmeticRuleCount();
    }

    public long lastUpdate() {
        return prefs().getLong("lists_updated", 0);
    }

    /** Re-reads the built-in and downloaded lists on a background thread. */
    public void reload() {
        worker.execute(() -> {
            FilterEngine e = new FilterEngine();
            try (InputStream in = ApplicationLoader.applicationContext.getAssets().open("conuse/filters_basic.txt")) {
                e.addList(new String(readAll(in), StandardCharsets.UTF_8));
            } catch (Exception ex) {
                FileLog.e(ex);
            }
            for (String[] l : LISTS) {
                File f = new File(folder(), l[2]);
                if (f.exists()) {
                    try (InputStream in = new java.io.FileInputStream(f)) {
                        e.addList(new String(readAll(in), StandardCharsets.UTF_8));
                    } catch (Exception ex) {
                        FileLog.e(ex);
                    }
                }
            }
            engine = e;
            cssCache.clear();
            loaded = true;
        });
    }

    /** Weekly refresh, only when the user allows automatic updates. */
    public void updateIfDue() {
        if (com.conuse.browser.engine.BrowserEngine.EngineFactory.usesGecko()) {
            // GeckoView blocks with uBlock Origin; our lists are only used by the WebView engine.
            // Drop old downloads (~3.6 MB) and let a later switch to WebView fetch them again.
            worker.execute(() -> {
                boolean removed = false;
                for (String[] l : LISTS) {
                    removed |= new File(folder(), l[2]).delete();
                }
                if (removed) {
                    prefs().edit().remove("lists_updated").apply();
                }
            });
            return;
        }
        if (BrowserStore.autoUpdateLists() && System.currentTimeMillis() - lastUpdate() > UPDATE_EVERY_MS) {
            update(null);
        }
    }

    /** Downloads the standard lists now. {@code done} gets null or an error text (UI thread). */
    public interface Done {
        void run(String error);
    }

    private final java.util.List<Done> pendingUpdates = new java.util.ArrayList<>();

    public synchronized void update(Done done) {
        if (done != null) {
            pendingUpdates.add(done);
        }
        if (updating) {
            return;
        }
        updating = true;
        worker.execute(() -> {
            String error = null;
            int ok = 0;
            for (String[] l : LISTS) {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(l[1]).openConnection();
                    c.setConnectTimeout(10_000);
                    c.setReadTimeout(30_000);
                    c.setRequestProperty("User-Agent", "Conuse");
                    if (c.getResponseCode() != 200) {
                        error = l[0] + ": HTTP " + c.getResponseCode();
                        continue;
                    }
                    byte[] data;
                    try (InputStream in = c.getInputStream()) {
                        data = readAll(in);
                    }
                    String head = new String(data, 0, Math.min(200, data.length), StandardCharsets.UTF_8);
                    if (!head.contains("[Adblock") && !head.startsWith("!")) {
                        error = l[0] + ": not a filter list";
                        continue;
                    }
                    File tmp = new File(folder(), l[2] + ".tmp");
                    try (FileOutputStream os = new FileOutputStream(tmp)) {
                        os.write(data);
                    }
                    File dst = new File(folder(), l[2]);
                    if (!tmp.renameTo(dst)) {
                        dst.delete();
                        tmp.renameTo(dst);
                    }
                    ok++;
                } catch (Exception e) {
                    error = l[0] + ": " + e.getClass().getSimpleName();
                }
            }
            if (ok > 0) {
                prefs().edit().putLong("lists_updated", System.currentTimeMillis()).apply();
            }
            reload();
            final String err = error;
            final java.util.List<Done> callbacks;
            synchronized (AdBlocker.this) {
                updating = false;
                callbacks = new java.util.ArrayList<>(pendingUpdates);
                pendingUpdates.clear();
            }
            if (!callbacks.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    for (Done cb : callbacks) {
                        cb.run(err);
                    }
                });
            }
        });
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    // ---- PageRules ----

    private static boolean youTubePage(String pageUrl) {
        return UrlInput.isYouTube(UrlInput.host(pageUrl));
    }

    /** YouTube ad blocking is on (YouTube section on + its "Block YouTube ads" switch). */
    public static boolean youTubeAds() {
        return BrowserStore.youTubeFeature(YouTubeScripts.Feature.BLOCK_ADS);
    }

    /** The document-start script for YouTube origins, or null when YouTube ad blocking is off. */
    public String youTubeStartScript() {
        return youTubeAds() ? YouTubeScripts.adScript() : null;
    }

    @Override
    public boolean shouldBlock(String url, String pageUrl) {
        if (youTubePage(pageUrl)) {
            // YouTube follows its own switch, so it can be on while the general blocker is off
            return youTubeAds() && engine.shouldBlock(url, pageUrl);
        }
        if (!BrowserStore.adBlock()) {
            return false;
        }
        return engine.shouldBlock(url, pageUrl);
    }

    @Override
    public String documentStartScript(String pageUrl) {
        return pageScript(pageUrl);
    }

    @Override
    public String pageScript(String pageUrl) {
        if (youTubePage(pageUrl)) {
            List<YouTubeScripts.Feature> on = BrowserStore.youTubeFeatures();
            String hide = on.isEmpty() ? "" : YouTubeScripts.script(on);
            // the ad script also runs here (it is safe to repeat) in case the page started before it was registered
            String ads = youTubeAds() ? YouTubeScripts.adScript() : "";
            String js = ads + hide;
            return js.isEmpty() ? null : js;
        }
        String shorts = shortVideos(pageUrl);
        if (shorts != null) {
            return shorts;
        }
        if (!BrowserStore.adBlock()) {
            return null;
        }
        String host = UrlInput.host(pageUrl);
        if (host.isEmpty()) {
            return null;
        }
        String css = cssCache.get(host);
        if (css == null) {
            css = engine.cssFor(pageUrl);
            if (cssCache.size() > 50) {
                cssCache.clear();
            }
            cssCache.put(host, css);
        }
        return css.isEmpty() ? null : YouTubeScripts.styleScript("conuse-adblock", css);
    }

    /**
     * Page CSS + script for a GeckoView tab, sent through the helper extension: the YouTube cleaner
     * (and the ad-skip fallback) on YouTube. Network ad blocking and cosmetic filters on other sites
     * are done by uBlock Origin in Gecko, so nothing else is injected. Shield off for the site = nothing.
     */
    public String[] geckoPage(String pageUrl, boolean shieldOff) {
        if (!youTubePage(pageUrl)) {
            return new String[]{null, shortVideos(pageUrl)};
        }
        // sent even with nothing to hide, so switching a feature off also clears it from an open page
        String hide = YouTubeScripts.script(BrowserStore.youTubeFeatures());
        String ads = youTubeAds() && !shieldOff ? YouTubeScripts.adSkipScript() : "";
        return new String[]{null, hide + ads};
    }

    private static String shortVideos(String pageUrl) {
        return BrowserStore.youTubeFeature(YouTubeScripts.Feature.SHORTS) ? ShortVideos.script(UrlInput.host(pageUrl)) : null;
    }
}

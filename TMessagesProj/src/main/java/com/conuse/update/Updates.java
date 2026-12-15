/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;

import com.conuse.links.ConuseLinks;
import com.conuse.ui.L;
import com.conuse.update.core.Release;
import com.conuse.update.core.ReleaseParser;
import com.conuse.update.core.UpdatePlan;
import com.conuse.update.core.Variant;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-app updates from GitHub Releases ({@link ConuseLinks#GITHUB_REPO}), read through GitHub's public
 * API: no token, no account. One small request (the list of releases); repeated checks send the last
 * ETag, so an unchanged list costs a few hundred bytes and does not count against GitHub's limit.
 *
 * When: quietly when Conuse comes to the front (at most every 6 h), once a day in the background
 * (JobScheduler: any network, battery not low), and on "Check for update".
 */
public final class Updates {

    public static final String PREFS = "conuse_update";
    private static final long AUTO_EVERY_MS = 6 * 60 * 60 * 1000L;
    private static final int JOB_ID = 70021;

    public enum Status { NEVER, OK, OFFLINE, NOT_PUBLIC, RATE_LIMIT, ERROR }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ConuseUpdate");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private static volatile List<Release> releases;
    private static volatile boolean loaded;
    private static volatile boolean checking;

    private Updates() {
    }

    // ---- state ----

    static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int installedCode() {
        try {
            Context c = ApplicationLoader.applicationContext;
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String installedName() {
        return org.telegram.messenger.BuildConfig.CONUSE_VERSION_NAME;
    }

    public static List<Release> releases() {
        ensureLoaded();
        List<Release> r = releases;
        return r != null ? r : Collections.emptyList();
    }

    public static UpdatePlan plan() {
        return UpdatePlan.of(releases(), installedCode(), prefs().getInt("dismissed_code", 0));
    }

    /** Show the small "Update" badge next to the Telegram | Browser buttons. */
    public static boolean badge() {
        return plan().badge;
    }

    /** "Don't remind me about this version" (still shown on the Update page). */
    public static void dismissBadge() {
        UpdatePlan p = plan();
        if (p.latest != null) {
            prefs().edit().putInt("dismissed_code", p.latest.versionCode).apply();
            changed();
        }
    }

    public static Status status() {
        int s = prefs().getInt("status", 0);
        return s >= 0 && s < Status.values().length ? Status.values()[s] : Status.NEVER;
    }

    public static long lastCheck() {
        return prefs().getLong("last_check", 0);
    }

    /** One friendly line about the last check. */
    public static String statusText() {
        switch (status()) {
            case OFFLINE:
                return L.t("No internet. Connect and tap “Check for update”.",
                        "इंटरनेट नहीं है। कनेक्ट करके “अपडेट देखें” दबाएँ।");
            case NOT_PUBLIC:
                return L.t("Updates are not available yet: the Conuse page on GitHub is still private. They start working once it is public.",
                        "अपडेट अभी उपलब्ध नहीं हैं: GitHub पर Conuse का पेज अभी प्राइवेट है। पब्लिक होते ही अपडेट काम करेंगे।");
            case RATE_LIMIT: {
                long reset = prefs().getLong("rate_reset", 0) * 1000L;
                String at = reset > 0 ? DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(reset)) : "";
                return L.t("GitHub asks to wait a little (too many checks from this network). Try again" + (at.isEmpty() ? " later." : " after " + at + "."),
                        "GitHub थोड़ा रुकने को कह रहा है (इस नेटवर्क से बहुत ज़्यादा चेक)। " + (at.isEmpty() ? "बाद में" : at + " के बाद") + " फिर कोशिश करें।");
            }
            case ERROR:
                return L.t("GitHub did not answer right now (" + prefs().getString("error", "") + "). Try again later.",
                        "GitHub ने अभी जवाब नहीं दिया (" + prefs().getString("error", "") + ")। बाद में कोशिश करें।");
            case OK: {
                UpdatePlan p = plan();
                if (p.latest == null) {
                    return L.t("No Conuse release is published yet.", "अभी कोई Conuse रिलीज़ प्रकाशित नहीं हुई है।");
                }
                return p.available
                        ? L.t("A new version is ready: " + p.latest.label(), "नया वर्ज़न तैयार है: " + p.latest.label())
                        : L.t("You have the newest version.", "आपके पास सबसे नया वर्ज़न है।");
            }
            default:
                return L.t("Not checked yet.", "अभी चेक नहीं किया।");
        }
    }

    /** User's build choice, or null = automatic. */
    public static Variant variantChoice() {
        return Variant.fromKey(prefs().getString("variant", null));
    }

    public static void setVariantChoice(Variant v) {
        prefs().edit().putString("variant", v == null ? null : v.name()).apply();
        changed();
    }

    public static Variant autoVariant() {
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        try {
            ((android.app.ActivityManager) ApplicationLoader.applicationContext.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        } catch (Exception ignore) {
        }
        return Variant.choose(Build.SUPPORTED_ABIS, mi.totalMem);
    }

    public static Variant variant() {
        Variant v = variantChoice();
        return v != null && v.canRun(Build.SUPPORTED_ABIS) ? v : autoVariant();
    }

    // ---- listeners (UI thread) ----

    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    static void changed() {
        AndroidUtilities.runOnUIThread(() -> {
            for (Runnable r : listeners) {
                try {
                    r.run();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        });
    }

    // ---- checking ----

    /** Conuse came to the front: quiet check if the last one is old, What's New once after an update. */
    public static void onAppForeground() {
        schedule();
        if (System.currentTimeMillis() - lastCheck() > AUTO_EVERY_MS) {
            check(false, null);
        }
    }

    /** Runs the check on a background thread; done runs on the UI thread. */
    public static void check(boolean manual, Runnable done) {
        if (checking) {
            if (done != null) {
                addOnce(done);
            }
            return;
        }
        checking = true;
        if (done != null) {
            addOnce(done);
        }
        IO.execute(() -> {
            try {
                doCheck();
            } catch (Throwable t) {
                FileLog.e(t);
            } finally {
                checking = false;
                prefs().edit().putLong("last_check", System.currentTimeMillis()).apply();
                changed();
            }
        });
    }

    public static boolean isChecking() {
        return checking;
    }

    private static void addOnce(Runnable done) {
        Runnable[] holder = new Runnable[1];
        holder[0] = () -> {
            listeners.remove(holder[0]);
            done.run();
        };
        listeners.add(holder[0]);
    }

    private static String listUrl() {
        String base = "https://api.github.com/repos/" + ConuseLinks.GITHUB_REPO;
        if (BuildVars.DEBUG_VERSION) {
            // test builds only: a local mock server (adb reverse) stands in for GitHub
            base = prefs().getString("test_api", base);
        }
        return base + "/releases?per_page=20";
    }

    static boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    private static void doCheck() {
        ensureLoaded();
        SharedPreferences p = prefs();
        if (!online()) {
            p.edit().putInt("status", Status.OFFLINE.ordinal()).apply();
            return;
        }
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(listUrl()).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            c.setRequestProperty("User-Agent", "Conuse-Android-Updater");
            String etag = p.getString("etag", null);
            if (etag != null && cacheFile().exists()) {
                c.setRequestProperty("If-None-Match", etag);
            }
            int code = c.getResponseCode();
            if (code == 200) {
                String body = readAll(c.getInputStream());
                List<Release> list = ReleaseParser.parseList(body);
                writeCache(body);
                releases = list;
                p.edit().putInt("status", Status.OK.ordinal()).putString("etag", c.getHeaderField("ETag")).apply();
            } else if (code == 304) {
                p.edit().putInt("status", Status.OK.ordinal()).apply();
            } else if (code == 404) {
                p.edit().putInt("status", Status.NOT_PUBLIC.ordinal()).apply();
            } else if ((code == 403 || code == 429) && ("0".equals(c.getHeaderField("x-ratelimit-remaining")) || code == 429)) {
                long reset = 0;
                try {
                    reset = Long.parseLong(c.getHeaderField("x-ratelimit-reset"));
                } catch (Exception ignore) {
                }
                p.edit().putInt("status", Status.RATE_LIMIT.ordinal()).putLong("rate_reset", reset).apply();
            } else {
                p.edit().putInt("status", Status.ERROR.ordinal()).putString("error", "HTTP " + code).apply();
            }
        } catch (java.io.IOException e) {
            p.edit().putInt("status", online() ? Status.ERROR.ordinal() : Status.OFFLINE.ordinal())
                    .putString("error", L.t("no connection to GitHub", "GitHub से कनेक्शन नहीं")).apply();
        } catch (Exception e) {
            FileLog.e(e);
            p.edit().putInt("status", Status.ERROR.ordinal()).putString("error", L.t("unreadable answer", "जवाब पढ़ा नहीं जा सका")).apply();
        } finally {
            if (c != null) {
                try {
                    InputStream err = c.getErrorStream();
                    if (err != null) {
                        err.close();
                    }
                } catch (Exception ignore) {
                }
            }
        }
    }

    static String readAll(InputStream in) throws java.io.IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 4 * 1024 * 1024) {
                    throw new java.io.IOException("answer too big");
                }
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ---- cache (last list of releases, so the page and badge work offline) ----

    static File dir() {
        File d = new File(ApplicationLoader.applicationContext.getFilesDir(), "conuse_update");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    private static File cacheFile() {
        return new File(dir(), "releases.json");
    }

    private static void writeCache(String body) {
        File f = cacheFile();
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            FileLog.e(e);
            return;
        }
        if (!tmp.renameTo(f)) {
            f.delete();
            tmp.renameTo(f);
        }
    }

    private static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        File f = cacheFile();
        if (!f.exists()) {
            return;
        }
        try {
            releases = ReleaseParser.parseList(readAll(new java.io.FileInputStream(f)));
        } catch (Exception e) {
            FileLog.e(e);
            f.delete();
        }
    }

    // ---- background check: once a day, any network, battery not low ----

    private static boolean scheduled;

    static void schedule() {
        if (scheduled) {
            return;
        }
        scheduled = true;
        try {
            Context c = ApplicationLoader.applicationContext;
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null || js.getPendingJob(JOB_ID) != null) {
                return;
            }
            JobInfo.Builder b = new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateCheckJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(24 * 60 * 60 * 1000L)
                    .setPersisted(true);
            if (Build.VERSION.SDK_INT >= 26) {
                b.setRequiresBatteryNotLow(true);
            }
            js.schedule(b.build());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Called by the background job. */
    static void checkInBackground(Runnable done) {
        if (System.currentTimeMillis() - lastCheck() < AUTO_EVERY_MS) {
            done.run();
            return;
        }
        IO.execute(() -> {
            try {
                if (!checking) {
                    checking = true;
                    doCheck();
                }
            } catch (Throwable t) {
                FileLog.e(t);
            } finally {
                checking = false;
                prefs().edit().putLong("last_check", System.currentTimeMillis()).apply();
                changed();
                done.run();
            }
        });
    }
}

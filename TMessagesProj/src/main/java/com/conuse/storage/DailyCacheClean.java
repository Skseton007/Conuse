/*
 * Conuse - unofficial Telegram client. GPL v2 or later.
 */
package com.conuse.storage;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import com.conuse.accounts.AccountSlots;
import com.conuse.browser.engine.gecko.GeckoHost;
import com.conuse.downloads.TransferTracker;
import com.conuse.update.UpdateDownload;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The cache Android shows in "App info" is cleared every night at 12 (owner's rule, 2026-12-23): all
 * IDs and the browser, by itself. Only that cache: downloaded photos, videos and files, chats, logins
 * and settings stay (those are deleted by hand in {@link StorageActivity}).
 *
 * <p>Left alone: whatever changed in the last minutes (somebody is using it), half-loaded files (a
 * paused download goes on from there), a story draft and an app update that is being loaded. A running
 * transfer postpones the clean, it is never stopped. A night missed (phone off) is made up at the next start.
 */
public final class DailyCacheClean {

    public static final String PREFS = "conuse_cache";
    private static final String ACTION = "com.conuse.storage.NIGHT";
    private static final int REQ = 0xCAC4;
    private static final long IN_USE_MS = 10 * 60_000L;
    private static final long PART_KEEP_MS = 3 * 86_400_000L;
    private static final long AGAIN_MS = 10 * 60_000L;
    private static boolean running;
    private static final Runnable missed = DailyCacheClean::runIfDue;

    private DailyCacheClean() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isOn() {
        return prefs().getBoolean("daily", true);
    }

    public static void setOn(boolean on) {
        prefs().edit().putBoolean("daily", on).apply();
        start();
    }

    public static long lastClean() {
        return prefs().getLong("last", 0);
    }

    public static long lastFreedBytes() {
        return prefs().getLong("last_bytes", 0);
    }

    static long midnight(long now, int days) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, days);
        return c.getTimeInMillis();
    }

    /** Any start of the app (UI thread): books the next midnight and makes up for a missed one. */
    public static void start() {
        try {
            Context c = ApplicationLoader.applicationContext;
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = PendingIntent.getBroadcast(c, REQ, new Intent(c, NightReceiver.class).setAction(ACTION),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            AndroidUtilities.cancelRunOnUIThread(missed);
            if (am == null) {
                return;
            }
            if (!isOn()) {
                am.cancel(pi);
                return;
            }
            long at = midnight(System.currentTimeMillis(), 1);
            if (com.conuse.crm.CrmSender.canExact(c)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
            AndroidUtilities.runOnUIThread(missed, 45_000); // not while the app is opening
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void runIfDue() {
        if (isOn() && lastClean() < midnight(System.currentTimeMillis(), 0)) {
            run(freed -> {
                if (freed < 0) {
                    AndroidUtilities.cancelRunOnUIThread(missed);
                    AndroidUtilities.runOnUIThread(missed, AGAIN_MS);
                }
            });
        }
    }

    public static final class NightReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            try {
                ApplicationLoader.postInitApplication();
            } catch (Throwable ignore) {
            }
            if (!isOn()) {
                return;
            }
            PendingResult result = goAsync();
            AndroidUtilities.runOnUIThread(() -> {
                start(); // tomorrow's
                run(freed -> {
                    if (freed < 0) {
                        AndroidUtilities.cancelRunOnUIThread(missed);
                        AndroidUtilities.runOnUIThread(missed, AGAIN_MS);
                    }
                    result.finish();
                });
            });
        }
    }

    public interface Done {
        /** freed bytes, or -1 when postponed because a transfer is running. */
        void run(long freedBytes);
    }

    static boolean transfersRunning() {
        try {
            for (TransferTracker.Item i : TransferTracker.getInstance().snapshot()) {
                if (i.state == TransferTracker.State.RUNNING) { // a paused one keeps its half-loaded file
                    return true;
                }
            }
        } catch (Throwable ignore) {
        }
        return false;
    }

    /** UI thread. Also the "Clear now" button. */
    public static void run(Done done) {
        if (running) {
            if (done != null) {
                done.run(0);
            }
            return;
        }
        if (transfersRunning()) {
            if (done != null) {
                done.run(-1);
            }
            return;
        }
        running = true;
        String browserDir = null;
        try {
            if (GeckoHost.isStarted()) { // while the browser runs it empties its own cache
                GeckoHost.get().runtime().getStorageController().clearData(6L); // ALL_CACHES
                browserDir = ".default";
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        final String skipBrowser = browserDir;
        Utilities.globalQueue.postRunnable(() -> {
            long[] freed = {0};
            List<String> gone = new ArrayList<>();
            try {
                long now = System.currentTimeMillis();
                for (File root : roots()) {
                    clean(root, root, now, skipBrowser, freed, gone);
                }
                forget(gone);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            prefs().edit().putLong("last", System.currentTimeMillis()).putLong("last_bytes", freed[0]).apply();
            AndroidUtilities.runOnUIThread(() -> {
                running = false;
                try {
                    ImageLoader.getInstance().clearMemory();
                } catch (Throwable ignore) {
                }
                if (done != null) {
                    done.run(freed[0]);
                }
            });
        });
    }

    /** App info's "Cache": the inner and the outer cache folder. */
    private static List<File> roots() {
        List<File> out = new ArrayList<>();
        Context c = ApplicationLoader.applicationContext;
        if (c.getCacheDir() != null) {
            out.add(c.getCacheDir());
        }
        File[] ext = c.getExternalCacheDirs();
        if (ext != null) {
            for (File f : ext) {
                if (f != null) {
                    out.add(f);
                }
            }
        }
        return out;
    }

    /** Background thread: what "Clear cache now" would free. */
    static long cacheBytes() {
        long s = 0;
        for (File f : roots()) {
            s += size(f);
        }
        return s;
    }

    static long size(File f) {
        if (f == null || !f.exists()) {
            return 0;
        }
        if (f.isFile()) {
            return f.length();
        }
        long s = 0;
        File[] list = f.listFiles();
        if (list != null) {
            for (File c : list) {
                s += size(c);
            }
        }
        return s;
    }

    private static boolean halfLoaded(String name) {
        return name.endsWith(".temp") || name.endsWith(".pt") || name.endsWith(".preload") || name.endsWith(".iv") || name.endsWith(".parts");
    }

    private static void clean(File root, File dir, long now, String skipSuffix, long[] freed, List<String> gone) {
        File[] list = dir.listFiles();
        if (list == null) {
            return;
        }
        for (File f : list) {
            String name = f.getName();
            if (f.isDirectory()) {
                boolean top = dir == root;
                if (top && ("drafts".equals(name) || skipSuffix != null && name.endsWith(skipSuffix)
                        || "conuse_update".equals(name) && UpdateDownload.state != UpdateDownload.State.IDLE && UpdateDownload.state != UpdateDownload.State.FAILED)) {
                    continue;
                }
                clean(root, f, now, skipSuffix, freed, gone);
                continue;
            }
            long age = now - f.lastModified();
            if (age >= 0 && age < IN_USE_MS || halfLoaded(name) && age < PART_KEEP_MS || ".nomedia".equals(name)) {
                continue;
            }
            long len = f.length();
            if (f.delete()) {
                freed[0] += len;
                gone.add(f.getPath());
            }
        }
    }

    /** Telegram's list of files must not point at deleted ones. */
    static void forget(List<String> paths) {
        if (paths.isEmpty()) {
            return;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (AccountSlots.isLive(a) && UserConfig.getInstance(a).isClientActivated()) {
                try {
                    FileLoader.getInstance(a).getFileDatabase().conuseForget(paths);
                    int account = a;
                    AndroidUtilities.runOnUIThread(() -> FileLoader.getInstance(account).checkCurrentDownloadsFiles());
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        }
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.storage;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.accounts.AccountSlots;
import com.conuse.downloads.TransferTracker;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.CacheControlActivity;

import java.io.File;

/**
 * "Clear cache every day" (default ON, user request 2026-12-12): the same folders Telegram's own
 * Clear Cache button empties (photos, videos, files, music, voice, stories, stickers/emoji cache,
 * other + temporary cache, logs). Everything stays in the Telegram cloud. Never touched: chats
 * (cache4.db), the CRM database, settings, quick-reply files, the browser, drafts.
 *
 * No background job: runs at most once a day, ~30 s after Conuse comes to the front, on a
 * background thread. Skipped (tried again next time) while a download or upload is running or
 * paused, so nothing in progress is lost. Prefs {@code conuse_cache}.
 */
public final class DailyCacheClean {

    public static final String PREFS = "conuse_cache";
    private static final long DAY_MS = 24L * 3600 * 1000;
    private static final long START_DELAY_MS = 30_000;
    private static boolean scheduled, running;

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
    }

    public static long lastClean() {
        return prefs().getLong("last", 0);
    }

    public static long lastFreedBytes() {
        return prefs().getLong("last_bytes", 0);
    }

    /** UI thread, when Conuse comes to the front. Cheap when nothing is due. */
    public static void maybeRun() {
        if (scheduled || running || !isOn()) {
            return;
        }
        if (System.currentTimeMillis() - lastClean() < DAY_MS) {
            return;
        }
        scheduled = true;
        AndroidUtilities.runOnUIThread(() -> {
            scheduled = false;
            if (!ApplicationLoader.mainInterfacePaused) {
                run(null); // only while Conuse is still in front; otherwise the next open tries again
            }
        }, START_DELAY_MS);
    }

    public interface Done {
        /** freed bytes, or -1 when skipped because a transfer is running. */
        void run(long freedBytes);
    }

    private static boolean transfersBusy() {
        try {
            for (TransferTracker.Item i : TransferTracker.getInstance().snapshot()) {
                if (i.state == TransferTracker.State.RUNNING || i.state == TransferTracker.State.PAUSED) {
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
            return;
        }
        if (transfersBusy()) {
            if (done != null) {
                done.run(-1);
            }
            return;
        }
        running = true;
        Utilities.globalQueue.postRunnable(() -> {
            long freed = 0;
            try {
                freed = cleanFolders();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final long f = freed;
            prefs().edit().putLong("last", System.currentTimeMillis()).putLong("last_bytes", f).apply();
            AndroidUtilities.runOnUIThread(() -> {
                running = false;
                try {
                    ImageLoader.getInstance().clearMemory();
                } catch (Throwable ignore) {
                }
                if (done != null) {
                    done.run(f);
                }
            });
        });
    }

    private static long size(File f) {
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
                if (!"drafts".equals(c.getName())) {
                    s += size(c);
                }
            }
        }
        return s;
    }

    private static long clean(File dir, int docType) {
        if (dir == null || !dir.exists()) {
            return 0;
        }
        long before = size(dir);
        CacheControlActivity.cleanDirJava(dir.getAbsolutePath(), docType, null, null);
        return Math.max(0, before - size(dir));
    }

    /** Same folders as Telegram's Clear Cache with everything selected. Background thread. */
    static long cleanFolders() {
        long freed = 0;
        int[] media = {FileLoader.MEDIA_DIR_IMAGE, FileLoader.MEDIA_DIR_IMAGE_PUBLIC, FileLoader.MEDIA_DIR_VIDEO,
                FileLoader.MEDIA_DIR_VIDEO_PUBLIC, FileLoader.MEDIA_DIR_DOCUMENT, FileLoader.MEDIA_DIR_FILES,
                FileLoader.MEDIA_DIR_AUDIO, FileLoader.MEDIA_DIR_STORIES};
        for (int type : media) {
            freed += clean(FileLoader.checkDirectory(type), 0);
        }
        File cache = FileLoader.checkDirectory(FileLoader.MEDIA_DIR_CACHE);
        if (cache != null) {
            freed += clean(new File(cache, "acache"), 0);   // stickers
            freed += clean(cache, 3);                       // emoji
            freed += clean(cache, 5);                       // other cache
            freed += clean(cache, 4);                       // temporary files
        }
        try {
            freed += clean(ApplicationLoader.getFilesDirFixed("rasterized/wallpaper"), 0);
        } catch (Throwable ignore) {
        }
        freed += clean(AndroidUtilities.getLogsDir(), 1);
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if ((a == 0 || AccountSlots.isUsed(a)) && UserConfig.getInstance(a).isClientActivated()) {
                try {
                    FileLoader.getInstance(a).clearFilePaths();
                    FileLoader.getInstance(a).checkCurrentDownloadsFiles();
                } catch (Throwable ignore) {
                }
            }
        }
        return freed;
    }
}

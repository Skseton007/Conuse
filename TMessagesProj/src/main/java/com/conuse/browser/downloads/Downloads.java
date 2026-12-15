/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import android.content.Context;
import android.net.Uri;
import android.webkit.MimeTypeMap;

import com.conuse.browser.core.FileNames;

import org.json.JSONArray;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** The browser's download list: add, pause, resume, cancel, retry, delete. At most three run at once. */
public final class Downloads {

    private static final int PARALLEL = 3;

    public interface Listener {
        void onDownloadsChanged();
    }

    private static final List<DownloadItem> items = new ArrayList<>();
    private static final Map<Long, DownloadJob> jobs = new HashMap<>();
    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static boolean loaded;

    private Downloads() {
    }

    private static File listFile() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "conuse_downloads.json");
    }

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        File f = listFile();
        if (!f.exists()) return;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Storage.copy(in, out);
            JSONArray a = new JSONArray(out.toString("UTF-8"));
            for (int i = 0; i < a.length(); i++) {
                items.add(DownloadItem.of(a.getJSONObject(i)));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    static synchronized void save() {
        try {
            JSONArray a = new JSONArray();
            for (DownloadItem d : items) {
                a.put(d.json());
            }
            File tmp = new File(listFile().getPath() + ".tmp");
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(a.toString().getBytes("UTF-8"));
            }
            tmp.renameTo(listFile());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Newest first. */
    public static synchronized List<DownloadItem> list() {
        load();
        return new ArrayList<>(items);
    }

    public static synchronized DownloadItem get(long id) {
        load();
        for (DownloadItem d : items) {
            if (d.id == id) return d;
        }
        return null;
    }

    public static void addListener(Listener l) {
        listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    static void changed() {
        AndroidUtilities.runOnUIThread(() -> {
            for (Listener l : listeners) l.onDownloadsChanged();
        });
    }

    public static DownloadItem file(String url, String userAgent, String disposition, String mime, String referrer) {
        DownloadItem d = new DownloadItem();
        d.url = url;
        d.userAgent = userAgent == null ? "" : userAgent;
        d.referrer = referrer == null || !referrer.startsWith("http") ? "" : referrer;
        d.mime = mime == null ? "" : mime;
        d.name = FileNames.guess(url, disposition);
        if (url.startsWith("data:")) {
            int end = url.indexOf(';') > 0 ? url.indexOf(';') : url.indexOf(',');
            if (d.mime.isEmpty() && end > 5) d.mime = url.substring(5, end);
            d.name = "file";
        }
        if (url.split("[?#]")[0].toLowerCase(Locale.ROOT).endsWith(".m3u8") || d.mime.toLowerCase(Locale.ROOT).contains("mpegurl")) {
            d.kind = DownloadItem.HLS;
            d.name = d.name.replaceAll("(?i)\\.m3u8$", "");
        } else if (FileNames.extension(d.name).isEmpty() && d.mime.contains("/")) {
            String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(d.mime.split(";")[0].trim());
            if (ext != null) d.name = d.name + "." + ext;
        }
        add(d);
        return d;
    }

    public static DownloadItem youtube(String pageUrl, String title, String choice) {
        DownloadItem d = new DownloadItem();
        d.kind = DownloadItem.YOUTUBE;
        d.url = pageUrl;
        d.choice = choice;
        d.name = FileNames.clean(title);
        add(d);
        return d;
    }

    private static void add(DownloadItem d) {
        synchronized (Downloads.class) {
            load();
            long id = System.currentTimeMillis();
            for (DownloadItem o : items) {
                if (o.id >= id) id = o.id + 1;
            }
            d.id = id;
            items.add(0, d);
        }
        save();
        schedule();
    }

    /** Starts queued downloads while there is room. */
    static void schedule() {
        synchronized (Downloads.class) {
            for (int i = items.size() - 1; i >= 0 && jobs.size() < PARALLEL; i--) {
                DownloadItem d = items.get(i);
                if (d.state == DownloadItem.QUEUED && !jobs.containsKey(d.id)) {
                    d.state = DownloadItem.RUNNING;
                    DownloadJob job = new DownloadJob(d);
                    jobs.put(d.id, job);
                    job.start();
                }
            }
        }
        save();
        DownloadService.update();
        changed();
    }

    static void finished(DownloadJob job) {
        boolean announce;
        synchronized (Downloads.class) {
            if (jobs.get(job.item.id) == job) jobs.remove(job.item.id);
            announce = items.contains(job.item) && (job.item.state == DownloadItem.DONE || job.item.state == DownloadItem.FAILED);
        }
        if (announce) DownloadService.announce(job.item);
        save();
        schedule();
    }

    static synchronized boolean busy() {
        return !jobs.isEmpty();
    }

    public static void pause(long id) {
        DownloadJob job;
        synchronized (Downloads.class) {
            DownloadItem d = get(id);
            if (d == null || d.state == DownloadItem.DONE) return;
            d.state = DownloadItem.PAUSED;
            d.speed = 0;
            job = jobs.get(id);
        }
        if (job != null) job.cancel();
        save();
        schedule();
    }

    public static void pauseAll() {
        // queued ones first, so none of them starts while the running ones stop
        for (DownloadItem d : list()) {
            if (d.state == DownloadItem.QUEUED) pause(d.id);
        }
        for (DownloadItem d : list()) {
            if (d.state == DownloadItem.RUNNING) pause(d.id);
        }
    }

    /** Resume a paused download or retry a failed one; keeps what is already on disk. */
    public static void resume(long id) {
        synchronized (Downloads.class) {
            DownloadItem d = get(id);
            if (d == null || d.state == DownloadItem.DONE || d.state == DownloadItem.RUNNING) return;
            d.state = DownloadItem.QUEUED;
            d.error = "";
        }
        save();
        schedule();
    }

    /** Removes the entry and its unfinished data; with {@code deleteFile} also the saved file. */
    public static void remove(long id, boolean deleteFile) {
        DownloadJob job;
        DownloadItem d;
        synchronized (Downloads.class) {
            d = get(id);
            if (d == null) return;
            d.state = DownloadItem.DONE == d.state ? DownloadItem.DONE : DownloadItem.PAUSED;
            job = jobs.get(id);
            items.remove(d);
        }
        if (job != null) job.cancel();
        File[] work = Storage.workDir().listFiles();
        if (work != null) {
            for (File f : work) {
                if (f.getName().startsWith(d.id + "_")) f.delete();
            }
        }
        if (deleteFile && !d.uri.isEmpty()) {
            Context c = ApplicationLoader.applicationContext;
            try {
                Uri u = Uri.parse(d.uri);
                if ("file".equals(u.getScheme())) new File(u.getPath()).delete();
                else c.getContentResolver().delete(u, null, null);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        save();
        schedule();
    }
}

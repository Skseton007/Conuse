/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import android.net.Uri;
import android.os.SystemClock;
import android.util.Base64;

import com.conuse.browser.core.Chunks;
import com.conuse.browser.core.HlsPlaylist;

import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs one download. Files from servers that allow ranges are fetched in 4 MB chunks over several
 * connections and can resume; each chunk must arrive with exactly its length. Others use one connection.
 */
final class DownloadJob extends Thread {

    private static final int TRIES = 4;

    final DownloadItem item;
    private volatile boolean cancelled;
    /** The site answers plain requests with a web page: use the browser's network (cookies) instead. */
    private boolean browser;
    /** Fastest recent connection, bytes per second. */
    private volatile long bestRate, bestRateTime;
    private long lastReport, lastBytes;

    DownloadJob(DownloadItem item) {
        super("conuse-download-" + item.id);
        this.item = item;
    }

    void cancel() {
        cancelled = true;
        interrupt();
    }

    private static final class Cancelled extends IOException {
    }

    /** Not an error: the connection was dropped on purpose to get a faster one. */
    private static final class Slow extends IOException {
    }

    private void check() throws Cancelled {
        if (cancelled) throw new Cancelled();
    }

    @Override
    public void run() {
        try {
            item.note = "";
            Uri saved;
            switch (item.kind) {
                case DownloadItem.HLS:
                    saved = hls();
                    break;
                case DownloadItem.YOUTUBE:
                    saved = youtube();
                    break;
                default:
                    saved = plain();
            }
            item.uri = saved.toString();
            item.state = DownloadItem.DONE;
        } catch (Throwable e) {
            if (!cancelled) {
                FileLog.e(e);
                item.state = DownloadItem.FAILED;
                item.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }
        item.speed = 0;
        item.note = "";
        Downloads.finished(this);
    }

    private Map<String, String> headers() {
        Map<String, String> h = new HashMap<>();
        if (!item.userAgent.isEmpty()) h.put("User-Agent", item.userAgent);
        if (!item.referrer.isEmpty()) h.put("Referer", item.referrer);
        return h;
    }

    private void pause(long ms) throws Cancelled {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new Cancelled();
        }
    }

    private File work(String suffix) {
        return new File(Storage.workDir(), item.id + "_" + suffix);
    }

    private synchronized void report() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastReport < 700) return;
        long bytes = item.received();
        if (lastReport != 0) item.speed = Math.max(0, (bytes - lastBytes) * 1000 / (now - lastReport));
        lastReport = now;
        lastBytes = bytes;
        Downloads.save();
        DownloadService.update();
        Downloads.changed();
    }

    // ---- a normal file ----

    private Uri plain() throws IOException {
        synchronized (item) {
            if (item.parts.isEmpty()) {
                DownloadItem.Part p = new DownloadItem.Part();
                p.url = item.url;
                item.parts.add(p);
            }
        }
        File file = work("0");
        if (item.url.startsWith("data:")) {
            int comma = item.url.indexOf(',');
            if (comma < 0) throw new IOException("Broken embedded file");
            String data = item.url.substring(comma + 1);
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(item.url.substring(0, comma).endsWith(";base64") ? Base64.decode(data, Base64.DEFAULT)
                        : URLDecoder.decode(data.replace("+", "%2B"), "UTF-8").getBytes("UTF-8"));
            }
            item.size = file.length();
            item.parts.clear();
            return Storage.publish(file, item.name, Storage.mimeFor(item.name, item.mime));
        }
        PageBody page = PageBody.take(item.url);
        try {
            boolean done = page != null && page.first(item.url) && fromPage(page, item.parts.get(0), file);
            if (!done) {
                if (!item.url.startsWith("http")) {
                    throw new IOException("The page no longer has this file. Open the page and download it again.");
                }
                try {
                    fetch(item.parts.get(0), file, headers());
                } catch (Cancelled e) {
                    throw e;
                } catch (IOException e) {
                    if (page == null || page.first(item.url) || !fromPage(page, item.parts.get(0), file)) {
                        throw e;
                    }
                }
            }
        } finally {
            if (page != null) {
                page.close();
            }
        }
        item.size = file.length();
        return Storage.publish(file, item.name, Storage.mimeFor(item.name, item.mime));
    }

    /** The bytes the page itself was sending. False = they broke off, ask the server. */
    private boolean fromPage(PageBody page, DownloadItem.Part part, File file) throws Cancelled {
        part.got = "";
        part.received = 0;
        part.done = false;
        part.total = page.length;
        try (OutputStream out = new FileOutputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = page.in.read(buf)) > 0) {
                check();
                out.write(buf, 0, n);
                part.received += n;
                report();
            }
        } catch (Cancelled e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            FileLog.e(e);
            part.total = -1;
            part.received = 0;
            return false;
        }
        if (page.length > 0 && file.length() < page.length) {
            part.total = -1;
            part.received = 0;
            return false;
        }
        part.total = file.length();
        part.done = true;
        return true;
    }

    /** Downloads one part to {@code file}, resuming what is there. */
    private void fetch(DownloadItem.Part part, File file, Map<String, String> headers) throws IOException {
        if (part.done && file.exists() && file.length() == part.total) return;
        part.done = false;
        Map<String, String> probe = new HashMap<>(headers);
        probe.put("Range", "bytes=0-0");
        long total;
        String validator;
        browser = false;
        Http.Response r = null;
        for (int attempt = 1; r == null; attempt++) {
            check();
            try {
                r = Http.get(part.url, probe, browser);
            } catch (IOException e) {
                // the browser itself may still get through (other network route, cookies)
                if (!browser && Http.canUseBrowser()) {
                    browser = true;
                } else if (attempt >= TRIES) {
                    throw e;
                } else {
                    pause(1500L * attempt);
                }
                continue;
            }
            String type = String.valueOf(r.header("content-type"));
            if (!browser && Http.canUseBrowser() && type.startsWith("text/html") && !item.mime.startsWith("text/html")
                    && !item.name.toLowerCase().contains(".htm")) {
                // a login or cookie page instead of the file: ask again with the browser's cookies
                r.close();
                r = null;
                browser = true;
            }
        }
        try {
            check();
            String type = String.valueOf(r.header("content-type")).toLowerCase();
            String ext = com.conuse.browser.core.FileNames.extension(item.name);
            if (type.startsWith("text/html") && !ext.isEmpty() && !ext.startsWith("htm") && !item.mime.startsWith("text/html")) {
                throw new IOException("This link opens a web page, not the file. Open it and download from there.");
            }
            // 416 = empty file: let the plain request handle it
            if (r.status >= 400 && r.status != 416) throw new IOException("The server answered " + r.status);
            total = r.status == 206 ? Chunks.totalFromContentRange(r.header("content-range")) : -1;
            validator = r.header("etag") != null ? r.header("etag") : String.valueOf(r.header("last-modified"));
        } finally {
            r.close();
        }
        if (total <= 0) {
            single(part, file, headers);
            return;
        }
        // the file on the server changed since the last try: start again
        if (part.total != total || !part.validator.equals(validator) || !file.exists()) {
            part.got = "";
            file.delete();
        }
        part.total = total;
        part.validator = validator;
        Chunks chunks = new Chunks(total);
        chunks.restore(part.got);
        part.received = chunks.received();
        // Some servers refuse many connections from one address: a connection that keeps failing while
        // others work just stops, and a round that ends with parts missing is run again with fewer.
        IOException[] failed = new IOException[1];
        int connections = com.conuse.browser.BrowserStore.downloadConnections();
        for (int round = 0; round < 4 && !chunks.complete() && failed[0] == null; round++) {
            check();
            ConcurrentLinkedQueue<Integer> todo = new ConcurrentLinkedQueue<>();
            for (int i = 0; i < chunks.got.length; i++) {
                if (!chunks.done(i)) todo.add(i);
            }
            int count = Math.max(1, Math.min(connections, todo.size()));
            AtomicInteger alive = new AtomicInteger(count);
            AtomicInteger working = new AtomicInteger();
            List<Thread> workers = new ArrayList<>();
            for (int w = 0; w < count; w++) {
                int delay = w * 300;
                Thread t = new Thread(() -> {
                    boolean worked = false;
                    try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
                        Thread.sleep(delay);
                        int strikes = 0;
                        Integer i;
                        while (!cancelled && failed[0] == null && (i = todo.poll()) != null) {
                            try {
                                chunk(part, chunks, i, out, headers);
                                strikes = 0;
                                if (!worked) {
                                    worked = true;
                                    working.incrementAndGet();
                                }
                            } catch (Cancelled e) {
                                throw e;
                            } catch (Slow e) {
                                todo.add(i);
                            } catch (IOException e) {
                                todo.add(i);
                                strikes++;
                                if (alive.get() > 1 && strikes >= 2) break;
                                if (strikes >= TRIES) {
                                    failed[0] = e;
                                    break;
                                }
                                Thread.sleep(800L * strikes);
                            }
                        }
                    } catch (Cancelled | InterruptedException ignore) {
                    } catch (IOException e) {
                        failed[0] = e;
                    } finally {
                        alive.decrementAndGet();
                    }
                }, getName() + "-" + w);
                workers.add(t);
                t.start();
            }
            for (Thread t : workers) {
                while (t.isAlive()) {
                    try {
                        t.join();
                    } catch (InterruptedException e) {
                        for (Thread o : workers) o.interrupt();
                    }
                }
            }
            connections = Math.max(1, Math.min(working.get(), count / 2));
        }
        part.got = chunks.save();
        check();
        if (failed[0] != null) throw failed[0];
        if (!chunks.complete() || file.length() != total) {
            part.got = "";
            throw new IOException("The file arrived incomplete");
        }
        part.done = true;
    }

    /** One request for what is still missing of chunk {@code i}. */
    private void chunk(DownloadItem.Part part, Chunks chunks, int i, RandomAccessFile out, Map<String, String> headers) throws IOException {
        check();
        byte[] buf = new byte[64 * 1024];
        long from = chunks.start(i) + chunks.got[i];
        long to = chunks.start(i) + chunks.length(i) - 1;
        Map<String, String> h = new HashMap<>(headers);
        h.put("Range", "bytes=" + from + "-" + to);
        try (Http.Response r = Http.get(part.url, h, browser)) {
            if (r.status != 206) throw new IOException("The server answered " + r.status);
            out.seek(from);
            int n;
            long windowStart = SystemClock.elapsedRealtime(), windowBytes = 0;
            while (!chunks.done(i) && (n = r.body.read(buf, 0, (int) Math.min(buf.length, chunks.length(i) - chunks.got[i]))) > 0) {
                check();
                out.write(buf, 0, n);
                windowBytes += n;
                long now = SystemClock.elapsedRealtime();
                if (now - windowStart >= 4000) {
                    long rate = windowBytes * 1000 / (now - windowStart);
                    // a connection on a much slower route than the others: drop it, a new one usually gets a fast route
                    if (now - bestRateTime < 30000 && rate * 10 < bestRate) {
                        synchronized (chunks) {
                            chunks.got[i] += n;
                            part.received += n;
                            part.got = chunks.save();
                        }
                        throw new Slow();
                    }
                    if (rate >= bestRate || now - bestRateTime > 10000) {
                        bestRate = rate;
                        bestRateTime = now;
                    }
                    windowStart = now;
                    windowBytes = 0;
                }
                synchronized (chunks) {
                    chunks.got[i] += n;
                    part.received += n;
                    part.got = chunks.save();
                }
                report();
            }
        }
        if (!chunks.done(i)) throw new IOException("A part of the file stopped early");
    }

    private void single(DownloadItem.Part part, File file, Map<String, String> headers) throws IOException {
        part.got = "";
        part.received = 0;
        item.note = "No resume on this server";
        try (Http.Response r = Http.get(part.url, headers, browser)) {
            if (r.status >= 400 || r.body == null) throw new IOException("The server answered " + r.status);
            part.total = r.contentLength();
            try (OutputStream out = new FileOutputStream(file)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = r.body.read(buf)) > 0) {
                    check();
                    out.write(buf, 0, n);
                    part.received += n;
                    report();
                }
            }
        }
        if (part.total >= 0 && file.length() != part.total) throw new IOException("The file arrived incomplete");
        part.total = file.length();
        part.done = true;
    }

    // ---- HLS stream ----

    private byte[] bytes(String url) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < TRIES; attempt++) {
            check();
            try (Http.Response r = Http.get(url, headers(), false)) {
                if (r.status >= 400 || r.body == null) throw new IOException("The server answered " + r.status);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Storage.copy(r.body, out);
                long expected = r.contentLength();
                if (expected >= 0 && r.header("content-encoding") == null && out.size() != expected) {
                    throw new IOException("A segment arrived incomplete");
                }
                return out.toByteArray();
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    private Uri hls() throws IOException {
        HlsPlaylist list = HlsPlaylist.parse(item.url, new String(bytes(item.url), "UTF-8"));
        if (!list.variants.isEmpty() && list.unsupported == null) {
            HlsPlaylist.Variant best = list.variants.get(0);
            for (HlsPlaylist.Variant v : list.variants) {
                if (v.height > best.height || (v.height == best.height && v.bandwidth > best.bandwidth)) best = v;
            }
            list = HlsPlaylist.parse(best.url, new String(bytes(best.url), "UTF-8"));
        }
        if (list.unsupported != null) throw new IOException(list.unsupported);
        List<String> urls = new ArrayList<>();
        if (list.init != null) urls.add(list.init);
        urls.addAll(list.segments);
        boolean mp4 = list.init != null;
        File joined = work("joined");
        synchronized (item) {
            if (item.parts.isEmpty()) {
                DownloadItem.Part p = new DownloadItem.Part();
                p.url = item.url;
                item.parts.add(p);
            }
        }
        // segments are appended in order; a resume continues after the last whole one
        DownloadItem.Part state = item.parts.get(0);
        int from = 0;
        long length = 0;
        if (!state.got.isEmpty() && joined.exists()) {
            String[] s = state.got.split(",");
            from = Integer.parseInt(s[0]);
            length = Long.parseLong(s[1]);
        }
        // several segments are fetched at once; they are still written in order
        ExecutorService pool = Executors.newFixedThreadPool(com.conuse.browser.BrowserStore.downloadConnections());
        Map<Integer, Future<byte[]>> pending = new HashMap<>();
        try (RandomAccessFile out = new RandomAccessFile(joined, "rw")) {
            out.setLength(length);
            out.seek(length);
            state.received = length;
            int ahead = from;
            for (int i = from; i < urls.size(); i++) {
                while (ahead < urls.size() && ahead < i + com.conuse.browser.BrowserStore.downloadConnections() * 2) {
                    String u = urls.get(ahead);
                    pending.put(ahead++, pool.submit(() -> bytes(u)));
                }
                byte[] data;
                try {
                    data = pending.remove(i).get();
                } catch (InterruptedException e) {
                    throw new Cancelled();
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
                    throw new IOException(e.getCause());
                }
                check();
                out.write(data);
                state.received = out.length();
                state.got = (i + 1) + "," + out.length();
                item.fraction = (i + 1) / (double) urls.size();
                report();
            }
        } finally {
            pool.shutdownNow();
        }
        if (!mp4) {
            // MPEG-TS plays in few gallery apps: repack it as MP4 (no re-encoding) when the phone can
            item.note = "Converting to MP4…";
            Downloads.changed();
            File repacked = work("mp4");
            try {
                Mux.remux(joined, repacked);
                joined.delete();
                joined = repacked;
                mp4 = true;
            } catch (IOException e) {
                FileLog.e(e);
                repacked.delete();
            }
        }
        item.size = joined.length();
        String name = item.name + (mp4 ? ".mp4" : ".ts");
        Uri saved = Storage.publish(joined, name, mp4 ? "video/mp4" : "video/mp2t");
        item.name = name;
        return saved;
    }

    // ---- YouTube ----

    private Uri youtube() throws IOException {
        item.note = "Asking YouTube…";
        Downloads.changed();
        YouTube.Streams s = YouTube.streams(item.url, item.choice);
        check();
        item.note = "";
        boolean audioOnly = s.videoUrl == null;
        List<String> urls = new ArrayList<>();
        if (s.videoUrl != null) urls.add(s.videoUrl);
        if (s.audioUrl != null) urls.add(s.audioUrl);
        synchronized (item) {
            while (item.parts.size() > urls.size()) item.parts.remove(item.parts.size() - 1);
            while (item.parts.size() < urls.size()) item.parts.add(new DownloadItem.Part());
        }
        List<File> files = new ArrayList<>();
        for (int i = 0; i < urls.size(); i++) {
            DownloadItem.Part p = item.parts.get(i);
            p.url = urls.get(i); // addresses are fresh on every run; size and ETag decide whether to resume
            File f = work(String.valueOf(i));
            files.add(f);
            fetch(p, f, new HashMap<>());
        }
        File result = files.get(0);
        String ext = audioOnly ? "m4a" : s.webm ? "webm" : "mp4";
        if (files.size() == 2) {
            item.note = "Joining picture and sound…";
            Downloads.changed();
            result = work("joined");
            Mux.join(files.get(0), files.get(1), result, s.webm);
            for (File f : files) f.delete();
        }
        check();
        item.size = result.length();
        String name = item.name.endsWith("." + ext) ? item.name : item.name + "." + ext;
        Uri saved = Storage.publish(result, name, audioOnly ? "audio/mp4" : s.webm ? "video/webm" : "video/mp4");
        item.name = name;
        return saved;
    }
}

package com.conuse.browser.downloads;

import org.telegram.messenger.AndroidUtilities;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The file a page has just started to send. Files made by a form or behind a link that works once cannot be asked
 * for a second time, so the download uses these bytes first and asks the server itself only when they break off.
 */
public final class PageBody {

    /** Bigger files are better fetched by the downloader (several connections, resume); this is their fallback. */
    private static final long SMALL = 20L << 20;
    private static final long KEEP_MS = 3 * 60_000;

    private static final Map<String, PageBody> waiting = new HashMap<>();

    public final InputStream in;
    public final long length;

    private PageBody(InputStream in, long length) {
        this.in = in;
        this.length = length;
    }

    /** length = -1 when unknown (such files are usually made on the spot). */
    public static void keep(String url, InputStream in, long length) {
        if (url == null || in == null) {
            return;
        }
        PageBody b = new PageBody(in, length);
        PageBody old;
        synchronized (waiting) {
            old = waiting.put(url, b);
        }
        if (old != null) {
            old.close();
        }
        AndroidUtilities.runOnUIThread(() -> {
            synchronized (waiting) {
                if (waiting.get(url) != b) {
                    return; // taken by its download
                }
                waiting.remove(url);
            }
            b.close();
        }, KEEP_MS);
    }

    /** Files that exist only inside the page ("blob:") can be saved while the page is still handing them over. */
    public static boolean has(String url) {
        synchronized (waiting) {
            return url != null && waiting.containsKey(url);
        }
    }

    static PageBody take(String url) {
        synchronized (waiting) {
            return waiting.remove(url);
        }
    }

    boolean first(String url) {
        return length < SMALL || !url.startsWith("http");
    }

    void close() {
        try {
            in.close();
        } catch (IOException | RuntimeException ignore) {
        }
    }
}

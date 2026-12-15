/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.engine.gecko.GeckoHost;

import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.WebRequest;
import org.mozilla.geckoview.WebResponse;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * GET with headers. Plain HTTP first (fast, parallel); when a site refuses (login or cookie needed) the
 * same request goes through Gecko's own network stack, which sends the browser's cookies.
 */
final class Http {

    static final class Response implements Closeable {
        int status;
        InputStream body;
        final Map<String, String> headers = new HashMap<>();
        private HttpURLConnection connection;

        String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        long contentLength() {
            try {
                return Long.parseLong(header("content-length"));
            } catch (Exception e) {
                return -1;
            }
        }

        @Override
        public void close() {
            try {
                if (body != null) body.close();
            } catch (IOException ignore) {
            }
            if (connection != null) connection.disconnect();
        }
    }

    private Http() {
    }

    /** Only when the browser already runs: Gecko's runtime can't be started from a download thread. */
    static boolean canUseBrowser() {
        return BrowserEngine.EngineFactory.usesGecko() && GeckoHost.isStarted();
    }

    static Response get(String url, Map<String, String> headers, boolean browserFirst) throws IOException {
        if (browserFirst && canUseBrowser()) {
            Response viaBrowser = gecko(url, headers);
            if (viaBrowser != null) return viaBrowser;
            throw new IOException("The browser couldn't fetch the file either");
        }
        Response r = direct(url, headers);
        if ((r.status == 401 || r.status == 403) && canUseBrowser()) {
            Response viaBrowser = gecko(url, headers);
            if (viaBrowser != null) {
                r.close();
                return viaBrowser;
            }
        }
        return r;
    }

    private static Response direct(String url, Map<String, String> headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept-Encoding", "identity");
        for (Map.Entry<String, String> h : headers.entrySet()) {
            c.setRequestProperty(h.getKey(), h.getValue());
        }
        Response r = new Response();
        r.connection = c;
        r.status = c.getResponseCode();
        for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
            if (h.getKey() != null && !h.getValue().isEmpty()) {
                r.headers.put(h.getKey().toLowerCase(Locale.ROOT), h.getValue().get(0));
            }
        }
        r.body = r.status < 400 ? c.getInputStream() : null;
        return r;
    }

    private static Response gecko(String url, Map<String, String> headers) {
        try {
            WebRequest.Builder b = new WebRequest.Builder(url);
            for (Map.Entry<String, String> h : headers.entrySet()) {
                if ("Referer".equalsIgnoreCase(h.getKey())) {
                    b.referrer(h.getValue());
                } else {
                    b.header(h.getKey(), h.getValue());
                }
            }
            WebResponse w = new GeckoWebExecutor(GeckoHost.get().runtime()).fetch(b.build()).poll(30000);
            if (w == null || w.statusCode >= 400 || w.body == null) {
                return null;
            }
            w.setReadTimeoutMillis(30000);
            Response r = new Response();
            r.status = w.statusCode;
            for (Map.Entry<String, String> h : w.headers.entrySet()) {
                r.headers.put(h.getKey().toLowerCase(Locale.ROOT), h.getValue());
            }
            r.body = w.body;
            return r;
        } catch (Throwable e) {
            return null;
        }
    }
}

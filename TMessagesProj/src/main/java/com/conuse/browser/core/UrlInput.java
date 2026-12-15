/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;

/** Address bar: decides whether the typed text is a web address or a search, and builds the URL. Pure Java. */
public final class UrlInput {

    public enum Engine {
        GOOGLE("Google", "https://www.google.com/search?q="),
        DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
        BRAVE("Brave Search", "https://search.brave.com/search?q="),
        BING("Bing", "https://www.bing.com/search?q="),
        STARTPAGE("Startpage", "https://www.startpage.com/do/search?q="),
        ECOSIA("Ecosia", "https://www.ecosia.org/search?q="),
        /** User's own URL with %s (BrowserStore.customSearch). */
        CUSTOM("Custom", "");

        public final String title;
        public final String prefix;

        Engine(String title, String prefix) {
            this.title = title;
            this.prefix = prefix;
        }

        public static Engine parse(String s) {
            try {
                return valueOf(s);
            } catch (Exception e) {
                return DUCKDUCKGO;
            }
        }
    }

    private UrlInput() {
    }

    /** URL to open for what the user typed. */
    public static String resolve(String typed, Engine engine) {
        String t = typed == null ? "" : typed.trim();
        if (t.isEmpty()) {
            return "about:blank";
        }
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("about:")
                || lower.startsWith("file:///android_asset/")) {
            return t;
        }
        if (looksLikeAddress(t)) {
            boolean local = lower.equals("localhost") || lower.startsWith("localhost:") || lower.startsWith("localhost/")
                    || lower.matches("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?([/?#].*)?$");
            return (local ? "http://" : "https://") + t;
        }
        return search(t, engine);
    }

    public static String search(String query, Engine engine) {
        try {
            return engine.prefix + URLEncoder.encode(query, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return engine.prefix + query;
        }
    }

    /** "example.com", "m.youtube.com/watch?v=1", "localhost:8080", "10.0.0.1" — no spaces, a dot or localhost, a plausible ending. */
    static boolean looksLikeAddress(String t) {
        if (t.contains(" ") || t.contains("\n")) {
            return false;
        }
        String host = t;
        int hash = host.indexOf('#');
        if (hash >= 0) {
            host = host.substring(0, hash);
        }
        int q = host.indexOf('?');
        if (q >= 0) {
            host = host.substring(0, q);
        }
        int slash = host.indexOf('/');
        if (slash >= 0) {
            host = host.substring(0, slash);
        }
        int colon = host.lastIndexOf(':');
        if (colon > 0) {
            String port = host.substring(colon + 1);
            if (!port.matches("\\d{1,5}")) {
                return false;
            }
            host = host.substring(0, colon);
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.equals("localhost")) {
            return true;
        }
        if (lower.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) {
            return true;
        }
        int dot = lower.lastIndexOf('.');
        if (dot <= 0 || dot == lower.length() - 1) {
            return false;
        }
        String tld = lower.substring(dot + 1);
        return tld.matches("[a-z]{2,24}|xn--[a-z0-9-]+") && lower.matches("[a-z0-9.-]+");
    }

    /** Host of a URL in lower case, or "" (no android.net.Uri, so it stays testable). */
    public static String host(String url) {
        if (url == null) {
            return "";
        }
        int start = url.indexOf("://");
        if (start <= 0) {
            return "";
        }
        for (int i = 0; i < start; i++) {
            char c = url.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.')) {
                return "";
            }
        }
        start += 3;
        int end = start;
        while (end < url.length()) {
            char c = url.charAt(end);
            if (c == '/' || c == '?' || c == '#') {
                break;
            }
            end++;
        }
        String h = url.substring(start, end);
        int at = h.lastIndexOf('@');
        if (at >= 0) {
            h = h.substring(at + 1);
        }
        int colon = h.lastIndexOf(':');
        if (colon >= 0) {
            h = h.substring(0, colon);
        }
        return h.toLowerCase(Locale.ROOT);
    }

    /** True for host or any sub-domain of domain. */
    public static boolean isOrUnder(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    public static boolean isYouTube(String host) {
        return isOrUnder(host, "youtube.com") || isOrUnder(host, "youtube-nocookie.com") || host.equals("youtu.be");
    }
}

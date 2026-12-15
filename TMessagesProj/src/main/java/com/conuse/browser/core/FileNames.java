/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

import java.net.URLDecoder;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Safe file names for downloads (pure). */
public final class FileNames {

    private static final Pattern STAR = Pattern.compile("filename\\*\\s*=\\s*(?:UTF-8|utf-8)''([^;]+)");
    private static final Pattern PLAIN = Pattern.compile("filename\\s*=\\s*(\"([^\"]*)\"|[^;]+)");

    private FileNames() {
    }

    public static String clean(String name) {
        String n = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        while (n.startsWith(".")) {
            n = n.substring(1).trim();
        }
        if (n.length() > 120) {
            int dot = n.lastIndexOf('.');
            String ext = dot >= 0 && dot > n.length() - 8 ? n.substring(dot) : "";
            n = n.substring(0, 120 - ext.length()).trim() + ext;
        }
        return n.isEmpty() ? "download" : n;
    }

    /** From Content-Disposition, else the last path part of the URL. */
    public static String guess(String url, String disposition) {
        if (disposition != null) {
            Matcher s = STAR.matcher(disposition);
            if (s.find()) {
                return clean(decode(s.group(1).trim()));
            }
            Matcher p = PLAIN.matcher(disposition);
            if (p.find()) {
                return clean(p.group(2) != null ? p.group(2) : p.group(1).trim());
            }
        }
        String path = url == null ? "" : url;
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        int h = path.indexOf('#');
        if (h >= 0) {
            path = path.substring(0, h);
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return clean(decode(path.substring(path.lastIndexOf('/') + 1)));
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    public static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 || dot == name.length() - 1 || name.length() - dot > 8 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}

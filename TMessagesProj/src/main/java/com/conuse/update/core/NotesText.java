/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update.core;

/**
 * Release notes for in-app screens. The release body is Markdown; its "What's New" part ends at the
 * marker line {@link #END_MARKER} (below it: which APK for which phone, checksums). Pure (unit-tested).
 */
public final class NotesText {

    public static final String END_MARKER = "<!-- end-whats-new -->";

    private NotesText() {
    }

    /** Only the "What's New" part (the whole text when there is no marker). */
    public static String inAppPart(String notes) {
        if (notes == null) {
            return "";
        }
        int end = notes.indexOf(END_MARKER);
        return (end >= 0 ? notes.substring(0, end) : notes).trim();
    }

    /** Markdown → plain text: headings lose '#', list items get '•', bold/code marks and links are simplified. */
    public static String plain(String md) {
        if (md == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (String line : md.replace("\r\n", "\n").split("\n", -1)) {
            String l = line.trim();
            if (l.startsWith("<!--") && l.endsWith("-->")) {
                continue;
            }
            while (l.startsWith("#")) {
                l = l.substring(1);
            }
            l = l.trim();
            if (l.startsWith("- ") || l.startsWith("* ")) {
                l = "• " + l.substring(2).trim();
            }
            l = l.replace("**", "").replace("__", "").replace("`", "");
            l = l.replaceAll("\\[([^\\]]+)\\]\\(([^)]+)\\)", "$1");
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(l);
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").trim();
    }
}

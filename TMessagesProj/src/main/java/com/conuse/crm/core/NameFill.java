/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

/**
 * Puts the person's name into a message: {name} = first name, {fullname} = full name. A text
 * without {name} gets the greeting line in front (default "Namaste {name} ji,"). An empty name
 * removes the placeholder and the "ji"/"sir" after it, so the text still reads well.
 */
public final class NameFill {

    private NameFill() {
    }

    /** Letters, digits, spaces and a few joiners only (emoji and symbols dropped). */
    public static String cleanName(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            int cp = raw.codePointAt(i);
            if (Character.isLetterOrDigit(cp) || Character.getType(cp) == Character.NON_SPACING_MARK
                    || Character.getType(cp) == Character.COMBINING_SPACING_MARK || cp == '.' || cp == '\'' || cp == '-') {
                b.appendCodePoint(cp);
            } else if (Character.isWhitespace(cp)) {
                b.append(' ');
            }
            i += Character.charCount(cp);
        }
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    public static String firstName(String first, String full) {
        String f = cleanName(first);
        if (f.isEmpty()) {
            f = cleanName(full);
        }
        int sp = f.indexOf(' ');
        return sp > 0 ? f.substring(0, sp) : f;
    }

    public static String fill(String template, String first, String full, String greeting) {
        String text = template == null ? "" : template.trim();
        if (!text.contains("{name}") && !text.contains("{fullname}") && greeting != null && !greeting.trim().isEmpty()) {
            text = greeting.trim() + "\n" + text;
        }
        String f = firstName(first, full);
        String fn = cleanName(full);
        if (fn.isEmpty()) {
            fn = f;
        }
        if (f.isEmpty()) {
            text = text.replaceAll("\\{(name|fullname)\\}\\s*(ji|jee|sir|madam|bhai|didi|dada|da)\\b", "{$1}");
            text = text.replace("{name}", "").replace("{fullname}", "");
            text = text.replaceAll("[ \\t]+([,!.?])", "$1").replaceAll("[ \\t]{2,}", " ");
            text = text.replaceAll("(?m)^[ \\t]+", "");
        } else {
            text = text.replace("{fullname}", fn).replace("{name}", f);
        }
        return text.trim();
    }
}

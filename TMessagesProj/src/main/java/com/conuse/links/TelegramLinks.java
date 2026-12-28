/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.links;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Which web addresses are Telegram's own, and the @username inside one. Pure. */
public final class TelegramLinks {

    private static final Pattern WEB = Pattern.compile(
            "^(?:https?://)?(?:www\\.)?(?:(?:t\\.me|telegram\\.me|telegram\\.dog)(/[^?#]*)?|([A-Za-z0-9_]{4,32})\\.t\\.me(?:/[^?#]*)?)(?:[?#].*)?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RESOLVE = Pattern.compile("^tg:(?://)?resolve\\?domain=([A-Za-z0-9_]{3,32})$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME = Pattern.compile("^@([A-Za-z0-9_]{3,32})$");
    private static final Pattern PROFILE = Pattern.compile("^/([A-Za-z0-9_]{3,32})/?$");

    private TelegramLinks() {
    }

    /**
     * A link the app should open itself instead of showing its web page: a chat, post, invite, sticker set…
     * Not the bare home page, and not the public web preview ("/s/name") or the share page.
     */
    public static boolean opensInApp(String url) {
        if (url == null) {
            return false;
        }
        Matcher m = WEB.matcher(url);
        if (!m.matches()) {
            return false;
        }
        if (m.group(2) != null) {
            return !m.group(2).equalsIgnoreCase("www");
        }
        String path = m.group(1);
        if (path == null || path.length() <= 1) {
            return false;
        }
        String low = path.toLowerCase();
        return !(low.startsWith("/s/") || low.equals("/s") || low.startsWith("/share") || low.startsWith("/iv")
                || low.startsWith("/js/") || low.startsWith("/css/") || low.startsWith("/img/"));
    }

    /** "@name", "t.me/name", "name.t.me" or "tg://resolve?domain=name" → "name"; anything else unchanged. */
    public static String searchText(String text) {
        if (text == null) {
            return null;
        }
        String s = text.trim();
        Matcher m = NAME.matcher(s);
        if (m.matches()) {
            return m.group(1);
        }
        m = RESOLVE.matcher(s);
        if (m.matches()) {
            return m.group(1);
        }
        m = WEB.matcher(s);
        if (m.matches()) {
            if (m.group(2) != null) {
                return m.group(2);
            }
            if (m.group(1) != null) {
                Matcher p = PROFILE.matcher(m.group(1));
                if (p.matches()) {
                    return p.group(1);
                }
            }
        }
        return text;
    }
}

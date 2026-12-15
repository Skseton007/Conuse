/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.branding;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites user-visible strings so the app calls itself "Conuse" instead of "Telegram".
 *
 * Strings reach the UI from two places: the bundled strings.xml and the language pack that
 * Telegram's servers send at runtime. Both pass through LocaleController.getStringV2(), which
 * calls {@link #apply(String)}, so one rule covers every screen without editing 500+ strings
 * (and without conflicts when upstream strings change).
 *
 * The app's own name is replaced. Names of Telegram's service and its official products are kept,
 * because renaming them would be false: "Telegram Premium", "Telegram Stars", "Telegram Desktop",
 * "Telegram's servers", "@telegram", "telegram.org", and so on.
 */
public final class Branding {

    public static final String APP_NAME = "Conuse";

    // Brand purple, used where upstream drew Telegram's logo blue (e.g. the intro sphere).
    public static final int LOGO_COLOR = 0xFF5B3CC4;

    // "Telegram" as a whole word, not part of a URL, username or path.
    private static final Pattern WORD = Pattern.compile("(?<![@/.\\w])Telegram(?!\\w|\\.\\w)");

    // Words that, when they follow "Telegram", mean Telegram's service or another official product.
    private static final Pattern KEEP_AFTER = Pattern.compile(
            "^(?:\\*\\*)?(?:'s|’s| ?Premium| ?Stars?| ?Passport| ?Business| ?Gateway| ?Gifts?| ?Ads| ?Desktop| ?Web"
                    + "| ?Wallet| ?Support| ?API| ?X\\b| ?Mini ?Apps?| ?for (?:Android|iOS|iPhone|iPad|macOS|Mac|Windows|Linux|desktop)"
                    + "| ?on (?:your |another |a )?(?:computer|desktop|PC|laptop|tablet|other device)"
                    + "| ?Bot API| ?messages| ?Features| ?apps? (?:on your other|on another|for %|where you)| ?Platform| ?Team| ?Notifications| ?FAQ| ?Translation| ?Gift Code| ?ID"
                    + "|(?:\\*\\*)? ?(?:accounts?|cloud|Ad\\b|features|users?|servers?|network|channels?|community|apps? on))");

    // Words that, when they come right before "Telegram", mean the network rather than this app.
    private static final Pattern KEEP_BEFORE = Pattern.compile(
            "(?:\\bon|\\boutside|\\bfrom|\\bvia|\\bacross|\\bjoined|\\bjoin|\\busing|\\bto other|\\bconnection to|\\bofficial) (?:\\*\\*)?$");

    private Branding() {
    }

    public static String apply(String value) {
        if (value == null || value.indexOf("Telegram") < 0) {
            return value;
        }
        // The version line in Settings ("Telegram for Android %1$s") names this app.
        if (value.startsWith("Telegram for Android %")) {
            return APP_NAME + " for Android " + value.substring("Telegram for Android ".length());
        }
        Matcher m = WORD.matcher(value);
        StringBuilder out = null;
        int last = 0;
        while (m.find()) {
            String after = value.substring(m.end(), Math.min(value.length(), m.end() + 48));
            String before = value.substring(Math.max(0, m.start() - 24), m.start());
            if (KEEP_AFTER.matcher(after).find() || KEEP_BEFORE.matcher(before).find()) {
                continue;
            }
            if (out == null) {
                out = new StringBuilder(value.length());
            }
            out.append(value, last, m.start()).append(APP_NAME);
            last = m.end();
        }
        if (out == null) {
            return value;
        }
        out.append(value, last, value.length());
        return out.toString();
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure: the per-chat AI consent rules (Telegram's Content Licensing terms: chat content may reach an
 * AI only with each person's explicit, informed consent for that chat) and the "minimum text" rule.
 */
public final class Consent {

    public static final int NONE = 0;
    public static final int YES = 1;
    public static final int NO = 2;
    /** "STOP AI": takes back an earlier yes. */
    public static final int STOP = 3;

    public static final String DEFAULT_TEXT = "Hi! Replies here can be written by an AI assistant. "
            + "Your messages would be sent to an AI service only to write the answer — never to train AI. "
            + "Reply YES to allow, or NO and I'll answer personally. You can send STOP AI at any time.";

    private static final Pattern YES_WORDS = Pattern.compile(
            "^(yes|y|yeah|yep|yup|ok|okay|okk|sure|allow|agree|i agree|haan|haa|ha|han|hn|ji|ji haan|haan ji|theek hai|thik hai"
                    + "|हाँ|हां|हा|जी|जी हाँ|ठीक है|হ্যাঁ|হ্যা|হাঁ|আচ্ছা|ঠিক আছে)$");
    private static final Pattern NO_WORDS = Pattern.compile(
            "^(no|n|nope|nah|don't|dont|do not|deny|na|nahi|nahin|nai|mat|no thanks|नहीं|नही|ना|না|না ধন্যবাদ)$");
    private static final Pattern STOP_WORDS = Pattern.compile("^(stop ai|ai stop|stop the ai|no ai|ai band karo|ai off)$");

    private Consent() {
    }

    /** The person's answer to the consent question, from their whole message. */
    public static int parse(String text) {
        if (text == null) {
            return NONE;
        }
        String raw = text.trim();
        if (raw.equals("👍") || raw.equals("👍🏻") || raw.equals("👍🏼") || raw.equals("👍🏽") || raw.equals("👍🏾") || raw.equals("👍🏿")) {
            return YES;
        }
        String t = raw.toLowerCase(Locale.ROOT).replaceAll("[\\s]+", " ").replaceAll("(?:[.!,?।]|🙏|😊|👍)+$", "").trim();
        if (t.isEmpty()) {
            return NONE;
        }
        if (STOP_WORDS.matcher(t).matches()) {
            return STOP;
        }
        if (YES_WORDS.matcher(t).matches() || t.equals("👍")) {
            return YES;
        }
        if (NO_WORDS.matcher(t).matches()) {
            return NO;
        }
        return NONE;
    }

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    /** 12-19 digits (cards, bank accounts), spaces or dashes allowed between groups. */
    private static final Pattern LONG_NUMBER = Pattern.compile("(?<![\\d])(?:\\d[ -]?){11,18}\\d(?![\\d])");
    /** Phone numbers: optional +, 8-15 digits with spaces/dashes/brackets. */
    private static final Pattern PHONE = Pattern.compile("(?<![\\w])\\+?\\(?\\d[\\d ()-]{6,16}\\d(?![\\w])");

    /**
     * Minimum text: blanks out e-mail addresses, card/account-like numbers and phone numbers before a
     * message is sent to an AI provider. Prices and short numbers stay (the AI needs "500", "2 days").
     */
    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String s = EMAIL.matcher(text).replaceAll("[email]");
        s = LONG_NUMBER.matcher(s).replaceAll("[number]");
        java.util.regex.Matcher m = PHONE.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            int digits = m.group().replaceAll("\\D", "").length();
            m.appendReplacement(out, digits >= 8 ? "[phone]" : java.util.regex.Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(out);
        return out.toString();
    }
}

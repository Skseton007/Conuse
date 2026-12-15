/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the control tags the model may put in its answer (see {@link PromptBuilder}) and returns
 * the clean text to send. Tags let the app, not the model, insert payment details and channel
 * posts word for word.
 */
public final class ReplyParser {

    public static final String TAG_UNKNOWN = "[[UNKNOWN]]";
    public static final String TAG_ABUSE = "[[ABUSE]]";
    public static final String TAG_BOT = "[[BOTQ]]";
    public static final String TAG_PAYMENT = "[[PAYMENT]]";

    private static final Pattern SHARE = Pattern.compile("\\[\\[\\s*SHARE\\s*:\\s*(\\d+)\\s*]]", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANY_TAG = Pattern.compile("\\[\\[[^\\]]{0,40}]]");

    public static final class Parsed {
        public boolean unknown;
        public boolean abuse;
        public boolean botQuestion;
        public boolean payment;
        public final List<Integer> shares = new ArrayList<>();
        /** Text with every tag removed; the payment tag position is kept as {@link #PAYMENT_SLOT}. */
        public String text = "";
    }

    /** Placeholder left where the payment details go. */
    public static final String PAYMENT_SLOT = "⟦PAYMENT⟧";

    private ReplyParser() {
    }

    public static Parsed parse(String raw) {
        Parsed p = new Parsed();
        if (raw == null) {
            return p;
        }
        String upper = raw.toUpperCase(Locale.ROOT);
        p.unknown = upper.contains(TAG_UNKNOWN);
        p.abuse = upper.contains(TAG_ABUSE);
        p.botQuestion = upper.contains(TAG_BOT);
        p.payment = upper.contains(TAG_PAYMENT);

        Matcher m = SHARE.matcher(raw);
        while (m.find()) {
            try {
                int n = Integer.parseInt(m.group(1));
                if (!p.shares.contains(n)) {
                    p.shares.add(n);
                }
            } catch (NumberFormatException ignore) {
            }
        }
        String text = raw.replaceAll("(?i)\\[\\[\\s*PAYMENT\\s*]]", PAYMENT_SLOT);
        text = ANY_TAG.matcher(text).replaceAll("");
        text = text.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").replaceAll("[ \\t]{2,}", " ").trim();
        p.text = text;
        return p;
    }

    /** Inserts the payment text (or removes the slot when null). */
    public static String fillPayment(String text, String payment) {
        if (text == null) {
            return "";
        }
        if (!text.contains(PAYMENT_SLOT)) {
            if (payment != null && !payment.isEmpty()) {
                return (text.isEmpty() ? "" : text + "\n\n") + payment;
            }
            return text;
        }
        String filled = text.replace(PAYMENT_SLOT, payment == null ? "" : payment);
        return filled.replaceAll("\\n{3,}", "\n\n").trim();
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

/**
 * The follow-up schedule. The "anchor" is the owner's last message after which the person went
 * quiet. Reminder n (0-based) is due {@code offsets[n]} units after the anchor (default units =
 * days, offsets 2, 7, 15). After the last one: stop. Any reply from the person ends the cycle;
 * the owner's next message starts a new one.
 */
public final class ReminderPlan {

    public static final int[] DEFAULT_DAYS = {2, 7, 15};

    private ReminderPlan() {
    }

    /** -1 when no reminder is left. */
    public static long dueAt(long anchorMs, int stage, int[] offsets, long unitMs) {
        if (anchorMs <= 0 || offsets == null || stage < 0 || stage >= offsets.length) {
            return -1;
        }
        return anchorMs + offsets[stage] * unitMs;
    }

    /** Parses "2,7,15" (1..90 each, increasing); falls back to the default. */
    public static int[] parse(String s) {
        if (s == null || s.trim().isEmpty()) {
            return DEFAULT_DAYS.clone();
        }
        String[] parts = s.trim().split("[,\\s]+");
        int[] out = new int[Math.min(parts.length, 6)];
        int prev = 0;
        try {
            for (int i = 0; i < out.length; i++) {
                int v = Integer.parseInt(parts[i].trim());
                if (v < 1 || v > 90 || v <= prev) {
                    return DEFAULT_DAYS.clone();
                }
                out[i] = v;
                prev = v;
            }
        } catch (NumberFormatException e) {
            return DEFAULT_DAYS.clone();
        }
        return out.length == 0 ? DEFAULT_DAYS.clone() : out;
    }

    public static String format(int[] offsets) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < offsets.length; i++) {
            if (i > 0) {
                b.append(", ");
            }
            b.append(offsets[i]);
        }
        return b.toString();
    }
}

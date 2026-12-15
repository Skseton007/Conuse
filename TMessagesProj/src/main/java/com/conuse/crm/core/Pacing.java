/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

import java.util.TimeZone;

/**
 * When the next reminder or bulk message may go out: inside the daily window, under the daily
 * limit, at least the minimum gap after the last one (plus a little random jitter so it does not
 * look like a machine), and never before the item is due.
 */
public final class Pacing {

    public static final class Rules {
        public int windowStartMin = 9 * 60;
        public int windowEndMin = 21 * 60;
        public int dailyLimit = 40;
        public long minGapMs = 3 * CrmTime.MIN;
        /** Extra random wait, 0..jitterMs. */
        public long jitterMs = 90_000;
    }

    private Pacing() {
    }

    /**
     * Earliest time to send an item that is due at {@code dueMs}.
     *
     * @param sentToday messages already sent today (reminders + bulk)
     * @param lastSent  time of the last one (0 = none)
     * @param jitter01  0..1 random number (tests pass a fixed one)
     */
    public static long nextSendTime(long now, long dueMs, int sentToday, long lastSent, Rules r, double jitter01, TimeZone tz) {
        long t = Math.max(now, dueMs);
        if (lastSent > 0) {
            t = Math.max(t, lastSent + r.minGapMs + (long) (r.jitterMs * jitter01));
        }
        if (sentToday >= r.dailyLimit && CrmTime.startOfDay(t, tz) == CrmTime.startOfDay(now, tz)) {
            t = CrmTime.addDays(now, 1, tz); // limit reached: tomorrow
        }
        return CrmTime.nextInWindow(t, r.windowStartMin, r.windowEndMin, tz);
    }

    public static boolean canSendNow(long now, int sentToday, long lastSent, Rules r, TimeZone tz) {
        return CrmTime.inWindow(now, r.windowStartMin, r.windowEndMin, tz)
                && sentToday < r.dailyLimit
                && (lastSent <= 0 || now - lastSent >= r.minGapMs);
    }
}

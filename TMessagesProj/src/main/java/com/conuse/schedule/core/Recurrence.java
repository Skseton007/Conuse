/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule.core;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * When a schedule sends. Repeats keep the same local clock time (also across daylight-saving
 * changes). Conuse books the next few sends on Telegram's own scheduled-messages list, so they go
 * out even while the app is closed; this class decides which dates to book. Pure Java, unit-tested.
 */
public final class Recurrence {

    public enum Repeat { NONE, DAILY, WEEKLY }

    /** Telegram accepts scheduled messages up to 365 days ahead; stay a little below. */
    public static final long MAX_AHEAD_SEC = 360L * 24 * 3600;
    /** A scheduled date must be at least this far in the future. */
    public static final long MIN_LEAD_SEC = 60;

    private Recurrence() {
    }

    /** How many future sends to keep booked on Telegram. */
    public static int bookAhead(Repeat r) {
        switch (r) {
            case DAILY:
                return 7;
            case WEEKLY:
                return 4;
            default:
                return 1;
        }
    }

    public static Repeat parse(String s) {
        try {
            return Repeat.valueOf(s);
        } catch (Exception e) {
            return Repeat.NONE;
        }
    }

    /** The n-th occurrence (0 = first) in local time. */
    public static long occurrence(long firstSec, Repeat r, int n, TimeZone tz) {
        if (r == Repeat.NONE || n == 0) {
            return firstSec;
        }
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(firstSec * 1000L);
        c.add(Calendar.DAY_OF_YEAR, r == Repeat.DAILY ? n : 7 * n);
        return c.getTimeInMillis() / 1000L;
    }

    /** Occurrences strictly after {@code afterSec}, at most {@code count}, not beyond the booking horizon. */
    public static List<Long> upcoming(long firstSec, Repeat r, long afterSec, long nowSec, int count, TimeZone tz) {
        List<Long> out = new ArrayList<>();
        if (count <= 0) {
            return out;
        }
        if (r == Repeat.NONE) {
            if (firstSec > afterSec && firstSec <= nowSec + MAX_AHEAD_SEC) {
                out.add(firstSec);
            }
            return out;
        }
        long step = r == Repeat.DAILY ? 86400L : 7 * 86400L;
        // jump close to afterSec, then walk (handles DST shifts of an hour)
        int n = afterSec > firstSec ? (int) Math.max(0, (afterSec - firstSec) / step - 1) : 0;
        for (int guard = 0; guard < 10_000 && out.size() < count; guard++, n++) {
            long t = occurrence(firstSec, r, n, tz);
            if (t > nowSec + MAX_AHEAD_SEC) {
                break;
            }
            if (t > afterSec) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * Dates to book now: keep {@link #bookAhead} future sends on Telegram. {@code booked} = dates
     * already booked (any order). Never re-books a date and skips dates too close to now.
     */
    public static List<Long> toBook(long firstSec, Repeat r, List<Long> booked, long nowSec, TimeZone tz) {
        long last = Long.MIN_VALUE;
        int future = 0;
        for (long b : booked) {
            last = Math.max(last, b);
            if (b > nowSec) {
                future++;
            }
        }
        int need = bookAhead(r) - future;
        if (need <= 0) {
            return new ArrayList<>();
        }
        if (r == Repeat.NONE && !booked.isEmpty()) {
            return new ArrayList<>();
        }
        long after = Math.max(last, nowSec + MIN_LEAD_SEC - 1);
        return upcoming(firstSec, r, after, nowSec, need, tz);
    }

    /** Next send at or after now, or -1 when a one-off is in the past. */
    public static long next(long firstSec, Repeat r, long nowSec, TimeZone tz) {
        List<Long> l = upcoming(firstSec, r, nowSec - 1, nowSec, 1, tz);
        return l.isEmpty() ? -1 : l.get(0);
    }
}

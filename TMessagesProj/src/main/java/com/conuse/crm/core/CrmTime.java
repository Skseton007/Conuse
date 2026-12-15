/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

import java.util.Calendar;
import java.util.TimeZone;

/** Pure time helpers: day keys, the sending window (default 9:00-21:00), day starts. Local time. */
public final class CrmTime {

    public static final long MIN = 60_000L;
    public static final long HOUR = 60 * MIN;
    public static final long DAY = 24 * HOUR;

    private CrmTime() {
    }

    private static Calendar cal(long ms, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz == null ? TimeZone.getDefault() : tz);
        c.setTimeInMillis(ms);
        return c;
    }

    /** yyyymmdd of the local day. */
    public static int dayKey(long ms, TimeZone tz) {
        Calendar c = cal(ms, tz);
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
    }

    public static int dayKey(long ms) {
        return dayKey(ms, null);
    }

    public static long startOfDay(long ms, TimeZone tz) {
        Calendar c = cal(ms, tz);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static long startOfDay(long ms) {
        return startOfDay(ms, null);
    }

    /** Start of the local day that is {@code days} after the day of {@code ms} (DST safe). */
    public static long addDays(long ms, int days, TimeZone tz) {
        Calendar c = cal(startOfDay(ms, tz), tz);
        c.add(Calendar.DAY_OF_MONTH, days);
        return c.getTimeInMillis();
    }

    /** Monday 00:00 of the week of {@code ms}. */
    public static long startOfWeek(long ms, TimeZone tz) {
        Calendar c = cal(startOfDay(ms, tz), tz);
        int dow = c.get(Calendar.DAY_OF_WEEK); // 1 = Sunday
        int back = (dow + 5) % 7;
        c.add(Calendar.DAY_OF_MONTH, -back);
        return c.getTimeInMillis();
    }

    public static long startOfMonth(long ms, TimeZone tz) {
        Calendar c = cal(startOfDay(ms, tz), tz);
        c.set(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    /** Minutes since local midnight. */
    public static int minuteOfDay(long ms, TimeZone tz) {
        Calendar c = cal(ms, tz);
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /**
     * True when {@code ms} is inside the daily window [startMin, endMin). A window whose end is
     * before its start runs over midnight (e.g. busy hours 21:00-09:00).
     */
    public static boolean inWindow(long ms, int startMin, int endMin, TimeZone tz) {
        int m = minuteOfDay(ms, tz);
        if (startMin == endMin) {
            return true;
        }
        if (startMin < endMin) {
            return m >= startMin && m < endMin;
        }
        return m >= startMin || m < endMin;
    }

    /** The first moment at or after {@code ms} that is inside the window (window must not wrap midnight). */
    public static long nextInWindow(long ms, int startMin, int endMin, TimeZone tz) {
        if (inWindow(ms, startMin, endMin, tz)) {
            return ms;
        }
        int m = minuteOfDay(ms, tz);
        long day = startOfDay(ms, tz);
        if (startMin < endMin && m < startMin) {
            return atMinute(day, startMin, tz);
        }
        return atMinute(addDays(ms, 1, tz), startMin, tz);
    }

    private static long atMinute(long dayStart, int minute, TimeZone tz) {
        Calendar c = cal(dayStart, tz);
        c.set(Calendar.HOUR_OF_DAY, minute / 60);
        c.set(Calendar.MINUTE, minute % 60);
        return c.getTimeInMillis();
    }

    /** Whole days between two instants (floor, by local day). */
    public static int daysBetween(long fromMs, long toMs, TimeZone tz) {
        long a = startOfDay(fromMs, tz);
        long b = startOfDay(toMs, tz);
        return (int) Math.round((b - a) / (double) DAY);
    }
}

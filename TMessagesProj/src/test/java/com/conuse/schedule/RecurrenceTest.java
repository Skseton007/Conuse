/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.conuse.schedule.core.Recurrence;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

public class RecurrenceTest {

    private static final TimeZone IST = TimeZone.getTimeZone("Asia/Kolkata");
    private static final TimeZone BERLIN = TimeZone.getTimeZone("Europe/Berlin");

    private static long at(TimeZone tz, int y, int m, int d, int h, int min) {
        Calendar c = Calendar.getInstance(tz);
        c.clear();
        c.set(y, m - 1, d, h, min, 0);
        return c.getTimeInMillis() / 1000L;
    }

    @Test
    public void oneOffIsBookedOnce() {
        long now = at(IST, 2026, 12, 6, 10, 0);
        long first = at(IST, 2026, 12, 7, 9, 0);
        List<Long> b = Recurrence.toBook(first, Recurrence.Repeat.NONE, new ArrayList<>(), now, IST);
        assertEquals(1, b.size());
        assertEquals(first, (long) b.get(0));
        List<Long> booked = new ArrayList<>(b);
        assertTrue(Recurrence.toBook(first, Recurrence.Repeat.NONE, booked, now, IST).isEmpty());
        // a one-off in the past is never booked
        assertTrue(Recurrence.toBook(now - 3600, Recurrence.Repeat.NONE, new ArrayList<>(), now, IST).isEmpty());
    }

    @Test
    public void dailyKeepsSevenBookedAndTopsUp() {
        long first = at(IST, 2026, 12, 6, 9, 0);
        long now = at(IST, 2026, 12, 6, 8, 0);
        List<Long> booked = new ArrayList<>(Recurrence.toBook(first, Recurrence.Repeat.DAILY, new ArrayList<>(), now, IST));
        assertEquals(7, booked.size());
        assertEquals(first, (long) booked.get(0));
        assertEquals(first + 6 * 86400L, (long) booked.get(6));
        // on day 3 after the send: three sent, three more to book, continuing after the last booked one
        long later = at(IST, 2026, 12, 8, 10, 0);
        List<Long> more = Recurrence.toBook(first, Recurrence.Repeat.DAILY, booked, later, IST);
        assertEquals(3, more.size());
        assertEquals(first + 7 * 86400L, (long) more.get(0));
        assertEquals(first + 9 * 86400L, (long) more.get(2));
    }

    @Test
    public void afterLongBreakItSkipsMissedDays() {
        long first = at(IST, 2026, 12, 1, 9, 0);
        List<Long> booked = new ArrayList<>();
        booked.add(first);
        long now = at(IST, 2026, 12, 20, 12, 0);
        List<Long> b = Recurrence.toBook(first, Recurrence.Repeat.DAILY, booked, now, IST);
        assertEquals(7, b.size());
        assertEquals(at(IST, 2026, 12, 21, 9, 0), (long) b.get(0));
    }

    @Test
    public void weeklyKeepsFourAndSameWeekday() {
        long first = at(IST, 2026, 12, 7, 18, 30);
        long now = at(IST, 2026, 12, 6, 0, 0);
        List<Long> b = Recurrence.toBook(first, Recurrence.Repeat.WEEKLY, new ArrayList<>(), now, IST);
        assertEquals(4, b.size());
        assertEquals(at(IST, 2026, 12, 28, 18, 30), (long) b.get(3));
    }

    @Test
    public void keepsLocalClockTimeOverDaylightSaving() {
        // Berlin switches to summer time on 29 March 2026
        long first = at(BERLIN, 2026, 3, 27, 9, 0);
        long day3 = Recurrence.occurrence(first, Recurrence.Repeat.DAILY, 3, BERLIN);
        assertEquals(at(BERLIN, 2026, 3, 30, 9, 0), day3);
        assertEquals(3 * 86400L - 3600, day3 - first);
    }

    @Test
    public void nothingTooCloseOrTooFar() {
        long now = at(IST, 2026, 12, 6, 9, 0);
        // first send 30 s from now is skipped (Telegram needs a little lead), next day is booked
        List<Long> b = Recurrence.toBook(now + 30, Recurrence.Repeat.DAILY, new ArrayList<>(), now, IST);
        assertEquals(now + 30 + 86400L, (long) b.get(0));
        assertTrue(Recurrence.toBook(now + 400L * 86400, Recurrence.Repeat.NONE, new ArrayList<>(), now, IST).isEmpty());
    }

    @Test
    public void nextSend() {
        long first = at(IST, 2026, 12, 1, 9, 0);
        long now = at(IST, 2026, 12, 6, 10, 0);
        assertEquals(at(IST, 2026, 12, 7, 9, 0), Recurrence.next(first, Recurrence.Repeat.DAILY, now, IST));
        assertEquals(-1, Recurrence.next(first, Recurrence.Repeat.NONE, now, IST));
        assertEquals(Recurrence.Repeat.WEEKLY, Recurrence.parse("WEEKLY"));
        assertEquals(Recurrence.Repeat.NONE, Recurrence.parse("bogus"));
    }
}

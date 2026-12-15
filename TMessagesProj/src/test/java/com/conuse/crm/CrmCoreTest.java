/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.LeadScore;
import com.conuse.crm.core.NameFill;
import com.conuse.crm.core.Pacing;
import com.conuse.crm.core.ReminderPlan;
import com.conuse.crm.core.Signals;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

public class CrmCoreTest {

    private static final TimeZone IST = TimeZone.getTimeZone("Asia/Kolkata");

    private static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(IST);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    // ---- time window

    @Test
    public void windowInsideAndOutside() {
        assertTrue(CrmTime.inWindow(at(2026, 12, 12, 9, 0), 540, 1260, IST));
        assertTrue(CrmTime.inWindow(at(2026, 12, 12, 20, 59), 540, 1260, IST));
        assertFalse(CrmTime.inWindow(at(2026, 12, 12, 21, 0), 540, 1260, IST));
        assertFalse(CrmTime.inWindow(at(2026, 12, 12, 8, 59), 540, 1260, IST));
    }

    @Test
    public void windowOverMidnight() {
        assertTrue(CrmTime.inWindow(at(2026, 12, 12, 23, 0), 1260, 540, IST));
        assertTrue(CrmTime.inWindow(at(2026, 12, 12, 2, 0), 1260, 540, IST));
        assertFalse(CrmTime.inWindow(at(2026, 12, 12, 12, 0), 1260, 540, IST));
    }

    @Test
    public void nextInWindowMovesToMorning() {
        assertEquals(at(2026, 12, 13, 9, 0), CrmTime.nextInWindow(at(2026, 12, 12, 22, 30), 540, 1260, IST));
        assertEquals(at(2026, 12, 12, 9, 0), CrmTime.nextInWindow(at(2026, 12, 12, 6, 0), 540, 1260, IST));
        long inside = at(2026, 12, 12, 15, 0);
        assertEquals(inside, CrmTime.nextInWindow(inside, 540, 1260, IST));
    }

    @Test
    public void dayKeyAndWeek() {
        assertEquals(20261212, CrmTime.dayKey(at(2026, 12, 12, 23, 59), IST));
        // 12 Dec 2026 is a Saturday; the week starts Monday 7 Dec
        assertEquals(at(2026, 12, 7, 0, 0), CrmTime.startOfWeek(at(2026, 12, 12, 10, 0), IST));
        assertEquals(3, CrmTime.daysBetween(at(2026, 12, 9, 23, 0), at(2026, 12, 12, 1, 0), IST));
    }

    // ---- pacing

    @Test
    public void pacingKeepsGapWindowAndLimit() {
        Pacing.Rules r = new Pacing.Rules();
        r.jitterMs = 0;
        long now = at(2026, 12, 12, 10, 0);
        // due now, last sent 1 min ago -> wait for the 3 min gap
        assertEquals(now + 2 * CrmTime.MIN, Pacing.nextSendTime(now, now, 5, now - CrmTime.MIN, r, 0, IST));
        // due at night -> next morning 9:00
        long night = at(2026, 12, 12, 22, 0);
        assertEquals(at(2026, 12, 13, 9, 0), Pacing.nextSendTime(now, night, 0, 0, r, 0, IST));
        // daily limit reached -> tomorrow 9:00
        assertEquals(at(2026, 12, 13, 9, 0), Pacing.nextSendTime(now, now, 40, 0, r, 0, IST));
        assertFalse(Pacing.canSendNow(now, 40, 0, r, IST));
        assertTrue(Pacing.canSendNow(now, 39, now - 4 * CrmTime.MIN, r, IST));
        assertFalse(Pacing.canSendNow(at(2026, 12, 12, 21, 30), 0, 0, r, IST));
    }

    // ---- reminder plan

    @Test
    public void reminderOffsets() {
        long anchor = at(2026, 12, 1, 12, 0);
        int[] o = ReminderPlan.DEFAULT_DAYS;
        assertEquals(anchor + 2 * CrmTime.DAY, ReminderPlan.dueAt(anchor, 0, o, CrmTime.DAY));
        assertEquals(anchor + 7 * CrmTime.DAY, ReminderPlan.dueAt(anchor, 1, o, CrmTime.DAY));
        assertEquals(anchor + 15 * CrmTime.DAY, ReminderPlan.dueAt(anchor, 2, o, CrmTime.DAY));
        assertEquals(-1, ReminderPlan.dueAt(anchor, 3, o, CrmTime.DAY));
        assertEquals(-1, ReminderPlan.dueAt(0, 0, o, CrmTime.DAY));
    }

    @Test
    public void reminderParse() {
        assertEquals("2, 7, 15", ReminderPlan.format(ReminderPlan.parse("2,7,15")));
        assertEquals("1, 3", ReminderPlan.format(ReminderPlan.parse(" 1 , 3 ")));
        assertEquals("2, 7, 15", ReminderPlan.format(ReminderPlan.parse("5,3")));      // not increasing
        assertEquals("2, 7, 15", ReminderPlan.format(ReminderPlan.parse("x")));
        assertEquals("2, 7, 15", ReminderPlan.format(ReminderPlan.parse("0,7")));      // below 1
    }

    // ---- names

    @Test
    public void nameFill() {
        assertEquals("Namaste Rahul ji,\nHello", NameFill.fill("Hello", "Rahul", "Rahul Sharma", "Namaste {name} ji,"));
        assertEquals("Hi Rahul, course?", NameFill.fill("Hi {name}, course?", "Rahul 🔥", "Rahul Sharma", "Namaste {name} ji,"));
        assertEquals("Namaste,\nHello", NameFill.fill("Hello", "", "", "Namaste {name} ji,"));
        assertEquals("Dear Rahul Sharma", NameFill.fill("Dear {fullname}", "Rahul", "Rahul Sharma", ""));
        assertEquals("রাহুল", NameFill.firstName("রাহুল দাস", ""));
        assertEquals("Hello", NameFill.fill("Hello", "Rahul", "Rahul", ""));
    }

    // ---- signals

    @Test
    public void priceAndPayment() {
        assertTrue(Signals.scan("What is the price?", false).has(Signals.PRICE));
        assertTrue(Signals.scan("course ki fees kitna hai", false).has(Signals.PRICE));
        assertTrue(Signals.scan("দাম কত?", false).has(Signals.PRICE));
        assertTrue(Signals.scan("UPI id bhejo", false).has(Signals.PAYMENT));
        assertFalse(Signals.scan("good morning", false).has(Signals.PRICE));
        assertFalse(Signals.scan("I'm prepared", false).has(Signals.PRICE)); // "rate" inside a word does not count
    }

    @Test
    public void refusalAndComplaint() {
        assertTrue(Signals.scan("Please don't message me again", false).has(Signals.REFUSAL));
        assertTrue(Signals.scan("mujhe nahi chahiye", false).has(Signals.REFUSAL));
        assertTrue(Signals.scan("আর লাগবে না", false).has(Signals.REFUSAL));
        assertTrue(Signals.scan("This is a fraud, I want a refund", false).has(Signals.COMPLAINT));
        assertTrue(Signals.scan("bakwas course hai", false).has(Signals.COMPLAINT));
        assertFalse(Signals.scan("don't message me", true).has(Signals.REFUSAL)); // only the customer's words count
    }

    @Test
    public void promises() {
        Signals.Result r = Signals.scan("I'll pay tomorrow", false);
        assertTrue(r.has(Signals.PROMISE));
        assertEquals(1, r.promiseDays);
        assertEquals(2, Signals.scan("parso payment kar dunga", false).promiseDays);
        assertTrue(Signals.scan("I will send the price tomorrow", true).has(Signals.PROMISE));
        assertEquals(3, Signals.scan("I will confirm in 3 days", false).promiseDays);
        assertFalse(Signals.scan("tomorrow is a holiday", false).has(Signals.PROMISE)); // no action
    }

    @Test
    public void referral() {
        assertEquals("Rahul", Signals.scan("Hi, Rahul sent me", false).referrer);
        assertEquals("Rahul", Signals.scan("Hi Rahul sent me. What is the price?", false).referrer);
        assertEquals("Rahul ji", Signals.scan("Namaste Rahul ji ne bheja", false).referrer);
        assertEquals("Amit bhai", Signals.scan("amit bhai ne bheja aapke paas", false).referrer.toLowerCase().equals("amit bhai") ? "Amit bhai" : "x");
        assertEquals("@priya_k", Signals.scan("referred by @priya_k", false).referrer);
        assertEquals("", Signals.scan("my friend sent me", false).referrer);
    }

    // ---- score

    @Test
    public void score() {
        int hot = LeadScore.score(6, 1, 1, 0, false, false, false, false);
        int cold = LeadScore.score(1, 0, 0, 90, false, false, false, false);
        assertTrue(hot > cold);
        assertTrue(hot >= 30);
        assertEquals(0, LeadScore.score(10, 3, 3, 0, false, true, false, false));
        assertEquals(0, LeadScore.score(10, 3, 3, 0, false, false, true, false));
    }

    // ---- CSV

    @Test
    public void csvCells() {
        assertEquals("\"a, b\"", CrmExport.cell("a, b"));
        assertEquals("'=SUM(A1)", CrmExport.cell("=SUM(A1)"));
        assertEquals("\"say \"\"hi\"\"\"", CrmExport.cell("say \"hi\""));
        assertEquals("one two", CrmExport.cell("one\ntwo"));
    }
}

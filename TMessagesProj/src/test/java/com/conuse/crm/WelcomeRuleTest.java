/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.crm.core.FreshCheck.Msg;
import com.conuse.crm.core.FreshCheck.OurSend;
import com.conuse.crm.core.Signals;
import com.conuse.crm.core.WelcomeRule;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Who gets the welcome message, and which words count as "no" or as a price question. */
public class WelcomeRuleTest {

    private static final long DAY = WelcomeRule.DAY_MS;
    private static final long T = 1_000 * DAY;
    private static final List<OurSend> NONE = Collections.emptyList();

    private static Msg in(int id, long at) {
        return new Msg(id, false, at, "hi");
    }

    private static Msg out(int id, long at, String text) {
        return new Msg(id, true, at, text);
    }

    private static int decide(boolean whole, long last, List<OurSend> ours, Msg... page) {
        return WelcomeRule.decide(Arrays.asList(page), whole, last, ours, "Welcome!");
    }

    @Test
    public void firstMessageEver() {
        assertEquals(WelcomeRule.FIRST, decide(true, 0, NONE, in(1, T)));
        // several messages in a row, and a check that only worked for the second one
        assertEquals(WelcomeRule.FIRST, decide(true, 0, NONE, in(3, T + 9000), in(2, T + 4000), in(1, T)));
        // the owner wrote first (a lead): their first answer still gets it
        assertEquals(WelcomeRule.FIRST, decide(true, 0, NONE, out(1, T - DAY, "Hello"), in(2, T)));
    }

    @Test
    public void againAfterAWeek() {
        assertEquals(WelcomeRule.AGAIN, decide(true, 0, NONE, in(1, T - 7 * DAY), out(2, T - 7 * DAY + 1, "ok"), in(3, T)));
        assertEquals(WelcomeRule.AGAIN, decide(true, T - 20 * DAY, NONE, in(1, T - 20 * DAY), in(9, T)));
        assertEquals(WelcomeRule.ANSWERED, decide(true, 0, NONE, in(1, T - 6 * DAY), out(2, T - 5 * DAY, "ok"), in(3, T)));
        // the owner's own message during their silence does not count as their message
        assertEquals(WelcomeRule.AGAIN, decide(true, 0, NONE, in(1, T - 10 * DAY), out(2, T - DAY, "still interested?"), in(3, T)));
    }

    @Test
    public void onlyOncePerVisit() {
        assertEquals(WelcomeRule.ALREADY, decide(true, T + 1000, NONE, in(1, T), out(2, T + 1000, "Welcome!"), in(3, T + DAY)));
        // sent, but the confirmation got lost: the text in the chat tells
        assertEquals(WelcomeRule.ALREADY, decide(true, 0, NONE, in(1, T), out(2, T + 1000, "Welcome!")));
    }

    @Test
    public void lateNewsStillCounts() {
        // missed while offline, never answered: the next message brings the welcome
        assertEquals(WelcomeRule.FIRST, decide(true, 0, NONE, in(1, T - 2 * DAY), in(2, T)));
        assertEquals(WelcomeRule.ANSWERED, decide(true, 0, NONE, in(1, T - 2 * DAY), out(2, T - DAY, "Hello sir"), in(3, T)));
        // Conuse's own busy reply is no answer
        List<OurSend> busy = Collections.singletonList(new OurSend(2, T + 5000, "I'll reply shortly"));
        assertEquals(WelcomeRule.FIRST, decide(true, 0, busy, in(1, T), out(2, T + 5000, "I'll reply shortly")));
        assertEquals(WelcomeRule.GONE, decide(true, 0, NONE, out(1, T, "x")));
    }

    @Test
    public void longChats() {
        List<Msg> page = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            page.add(in(100 + 2 * i, T + i * 3_600_000L));
            page.add(out(101 + 2 * i, T + i * 3_600_000L + 60_000, "answer " + i));
        }
        assertEquals(WelcomeRule.ANSWERED, WelcomeRule.decide(page, false, 0, NONE, "Welcome!"));
        page.clear();
        page.add(out(1, T - 9 * DAY, "offer"));
        page.add(in(2, T));
        assertEquals(WelcomeRule.AGAIN, WelcomeRule.decide(page, false, 0, NONE, "Welcome!"));
    }

    private static boolean no(String s) {
        return Signals.scan(s, false).has(Signals.REFUSAL);
    }

    private static boolean price(String s) {
        return Signals.scan(s, false).has(Signals.PRICE);
    }

    @Test
    public void noIsOnlyNoWhenNothingElseIsWanted() {
        assertFalse(no("Demo nahi chahiye, full course chahiye"));
        assertFalse(no("demo nahi chahiye full course chahiye"));
        assertFalse(no("I don't want to miss this course"));
        assertFalse(no("Demo nahi chahiye"));
        assertFalse(no("Mujhe discount nahi chahiye bas course de do"));
        assertFalse(no("not interested in demo, send me the price"));
        assertTrue(no("mujhe nahi chahiye"));
        assertTrue(no("course nahi chahiye"));
        assertTrue(no("Not interested"));
        assertTrue(no("No thanks, I am not interested"));
        assertTrue(no("ok but please don't message me again"));
        assertTrue(no("আর লাগবে না"));
        assertTrue(no("मुझे नहीं चाहिए"));
    }

    @Test
    public void courseIsNoPrice() {
        assertFalse(price("Course me kya kya hai?"));
        assertFalse(price("Course kab start hoga?"));
        assertTrue(price("Rs 500?"));
        assertTrue(price("rs500 ka hai kya"));
        assertTrue(price("500 rs?"));
        assertTrue(price("kitna fees hai?"));
        assertTrue(price("₹999?"));
    }
}

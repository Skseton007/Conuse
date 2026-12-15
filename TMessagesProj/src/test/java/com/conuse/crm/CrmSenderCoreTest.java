/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.conuse.crm.core.FreshCheck;
import com.conuse.crm.core.Retry;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** CRM sender rules: retry waits and the fresh check right before a reminder. */
public class CrmSenderCoreTest {

    private static final long MIN = 60_000L;
    private static final long DAY = 24 * 60 * MIN;

    @Test
    public void personWaitGrowsThenGivesUp() {
        assertEquals(2 * MIN, Retry.personWait(1, 1));
        assertEquals(5 * MIN, Retry.personWait(2, 1));
        assertEquals(15 * MIN, Retry.personWait(3, 1));
        assertEquals(45 * MIN, Retry.personWait(4, 1));
        assertEquals(-1, Retry.personWait(5, 1));
        assertEquals(-1, Retry.personWait(0, 1));
        for (int i = 1; i <= Retry.PERSON_TRIES; i++) {
            assertTrue("never a per-second retry", Retry.personWait(i, 1) >= MIN);
        }
        assertEquals(12_000, Retry.personWait(1, 0.1));
    }

    @Test
    public void networkWaitDoublesUpToHalfAnHour() {
        assertEquals(MIN, Retry.networkWait(1));
        assertEquals(2 * MIN, Retry.networkWait(2));
        assertEquals(4 * MIN, Retry.networkWait(3));
        assertEquals(30 * MIN, Retry.networkWait(6));
        assertEquals(30 * MIN, Retry.networkWait(500));
    }

    @Test
    public void floodSeconds() {
        assertEquals(420, Retry.floodSeconds("FLOOD_WAIT_420"));
        assertEquals(30, Retry.floodSeconds("FLOOD_PREMIUM_WAIT_30"));
        assertEquals(-1, Retry.floodSeconds("PEER_FLOOD"));
        assertEquals(-1, Retry.floodSeconds(null));
        assertEquals(-1, Retry.floodSeconds("FLOOD_WAIT_"));
    }

    private static FreshCheck.Msg in(int id, long t) {
        return new FreshCheck.Msg(id, false, t, "hi");
    }

    private static FreshCheck.Msg out(int id, long t, String text) {
        return new FreshCheck.Msg(id, true, t, text);
    }

    @Test
    public void noActivitySends() {
        long anchor = 100 * DAY;
        List<FreshCheck.Msg> h = Arrays.asList(out(10, anchor, "price is 500"), in(9, anchor - DAY));
        assertEquals(FreshCheck.SEND, FreshCheck.decide(h, anchor, new HashSet<>(), Collections.emptyList()).action);
    }

    @Test
    public void ourOwnReminderDoesNotRestart() {
        long anchor = 100 * DAY;
        long r1 = anchor + 2 * DAY;
        List<FreshCheck.OurSend> ours = Collections.singletonList(new FreshCheck.OurSend(11, r1 + 3000, "Hi Rahul, any update?"));
        // matched by message id
        List<FreshCheck.Msg> h = Arrays.asList(out(11, r1, "Hi Rahul, any update?"), out(10, anchor, "price is 500"));
        assertEquals(FreshCheck.SEND, FreshCheck.decide(h, anchor, new HashSet<>(), ours).action);
        // old rows without an id: matched by time + text
        List<FreshCheck.OurSend> noId = Collections.singletonList(new FreshCheck.OurSend(0, r1 + 20_000, "Hi Rahul, any update?"));
        assertEquals(FreshCheck.SEND, FreshCheck.decide(h, anchor, new HashSet<>(), noId).action);
    }

    @Test
    public void ownerWroteFromAnotherDeviceAfterReminder() {
        long anchor = 100 * DAY;
        long r1 = anchor + 2 * DAY;
        long desktop = anchor + 4 * DAY;
        List<FreshCheck.OurSend> ours = Collections.singletonList(new FreshCheck.OurSend(11, r1, "Hi Rahul, any update?"));
        List<FreshCheck.Msg> h = Arrays.asList(out(12, desktop, "Rahul, the batch starts Monday"), out(11, r1, "Hi Rahul, any update?"),
                out(10, anchor, "price is 500"));
        FreshCheck.Result r = FreshCheck.decide(h, anchor, new HashSet<>(), ours);
        assertEquals(FreshCheck.OWNER_WROTE, r.action);
        assertEquals(desktop, r.dateMs);
    }

    @Test
    public void ownerWroteBeforeFirstReminder() {
        long anchor = 100 * DAY;
        long later = anchor + DAY;
        List<FreshCheck.Msg> h = Arrays.asList(out(12, later, "one more thing"), out(10, anchor, "price is 500"));
        assertEquals(FreshCheck.OWNER_WROTE, FreshCheck.decide(h, anchor, new HashSet<>(), Collections.emptyList()).action);
    }

    @Test
    public void customerReplied() {
        long anchor = 100 * DAY;
        List<FreshCheck.Msg> h = Arrays.asList(in(12, anchor + DAY), out(10, anchor, "price is 500"));
        FreshCheck.Result r = FreshCheck.decide(h, anchor, new HashSet<>(), Collections.emptyList());
        assertEquals(FreshCheck.REPLIED, r.action);
        assertEquals(anchor + DAY, r.dateMs);
    }

    @Test
    public void ownerAnsweredAfterCustomerReplied() {
        long anchor = 100 * DAY;
        List<FreshCheck.Msg> h = Arrays.asList(out(13, anchor + 2 * DAY, "ok sending link"), in(12, anchor + DAY), out(10, anchor, "price"));
        assertEquals(FreshCheck.OWNER_WROTE, FreshCheck.decide(h, anchor, new HashSet<>(), Collections.emptyList()).action);
    }

    @Test
    public void startMessageItselfIsNotANewMessage() {
        long anchor = 100 * DAY;
        List<FreshCheck.Msg> h = Collections.singletonList(out(10, anchor + 1000, "price is 500"));
        assertEquals(FreshCheck.SEND, FreshCheck.decide(h, anchor, new HashSet<>(), Collections.emptyList()).action);
    }
}

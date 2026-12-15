package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.core.MessageCombiner;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class MessageCombinerTest {

    @Test
    public void singleMessageIsDueAfterFiveSeconds() {
        MessageCombiner<String> c = new MessageCombiner<>();
        assertEquals(5000, c.add("1:7", "hi", 0));
        assertTrue(c.dueKeys(4999).isEmpty());
        assertEquals(Collections.singletonList("1:7"), c.dueKeys(5000));
        assertEquals(Collections.singletonList("hi"), c.take("1:7"));
        assertFalse(c.has("1:7"));
    }

    @Test
    public void moreMessagesExtendTheWaitAndAreCombinedInOrder() {
        MessageCombiner<String> c = new MessageCombiner<>();
        c.add("1:7", "a", 0);
        assertEquals(8000, c.add("1:7", "b", 3000));
        assertEquals(12000, c.add("1:7", "c", 7000));
        assertTrue(c.dueKeys(9000).isEmpty());   // would have fired at 5 s without the extension
        assertEquals(1, c.dueKeys(12000).size());
        assertEquals(Arrays.asList("a", "b", "c"), c.take("1:7"));
    }

    @Test
    public void nonStopSenderIsCappedByMaxWait() {
        MessageCombiner<String> c = new MessageCombiner<>(5000, 20000);
        long t = 0;
        c.add("k", "m0", t);
        for (int i = 1; i <= 10; i++) {
            t += 3000;
            long deadline = c.add("k", "m" + i, t);
            assertTrue(deadline <= 20000);
        }
        assertEquals(1, c.dueKeys(20000).size());
        assertEquals(11, c.take("k").size());
    }

    @Test
    public void chatsAreIndependent() {
        MessageCombiner<String> c = new MessageCombiner<>();
        c.add("1:7", "a", 0);
        c.add("1:8", "b", 2000);
        assertEquals(5000, c.nextDeadline());
        assertEquals(Collections.singletonList("1:7"), c.dueKeys(5000));
        List<String> taken = c.take("1:7");
        assertEquals(Collections.singletonList("a"), taken);
        assertEquals(7000, c.nextDeadline());
        assertEquals(Collections.singletonList("1:8"), c.dueKeys(7000));
    }

    @Test
    public void cancelDropsTheBatch() {
        MessageCombiner<String> c = new MessageCombiner<>();
        c.add("1:7", "a", 0);
        c.add("2:7", "b", 0);
        c.cancel("1:7");
        c.cancelPrefix("2:");
        assertEquals(Long.MAX_VALUE, c.nextDeadline());
        assertTrue(c.take("1:7").isEmpty());
        assertEquals(0, c.size());
    }

    @Test
    public void nextDeadlineExcludingSkipsBusyKeys() {
        MessageCombiner<String> c = new MessageCombiner<>();
        c.add("1:7", "a", 0);
        c.add("1:8", "b", 2000);
        assertEquals(7000, c.nextDeadlineExcluding(Collections.singleton("1:7")));
        assertEquals(Long.MAX_VALUE, c.nextDeadlineExcluding(new java.util.HashSet<>(Arrays.asList("1:7", "1:8"))));
    }
}

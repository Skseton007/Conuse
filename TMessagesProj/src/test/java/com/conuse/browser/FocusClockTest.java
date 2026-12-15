package com.conuse.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.browser.core.FocusClock;

import org.junit.Test;

public class FocusClockTest {

    @Test
    public void limitExtendAndMidnightReset() {
        FocusClock c = new FocusClock();
        assertFalse(c.add("d1", 59, 1));
        assertTrue(c.add("d1", 1, 1));
        c.extend(5, 1);
        assertFalse(c.isOver(1));
        assertTrue(c.add("d1", 300, 1));
        assertFalse(c.add("d2", 10, 1));
        assertEquals(10, c.usedSeconds);
    }

    @Test
    public void offNeverEndsAndExtendCountsFromNow() {
        FocusClock c = new FocusClock();
        assertFalse(c.add("d", 100000, 0));
        c.extend(5, 30);
        assertFalse(c.isOver(30));
        assertTrue(c.add("d", 300, 30));
    }
}

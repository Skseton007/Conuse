package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.core.MemoryWindow;
import com.conuse.ai.core.MemoryWindow.Turn;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class MemoryWindowTest {

    private static final long MIN = 60_000;

    @Test
    public void emptyHistoryGivesNothing() {
        assertTrue(MemoryWindow.visible(new ArrayList<>(), 0).isEmpty());
        assertTrue(MemoryWindow.visible(null, 0).isEmpty());
    }

    @Test
    public void onlyLastThreePairsAreSeen() {
        List<Turn> all = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            all.add(new Turn("q" + i, "a" + i, i * MIN));
        }
        List<Turn> v = MemoryWindow.visible(all, 10 * MIN);
        assertEquals(3, v.size());
        assertEquals("q2", v.get(0).question);
        assertEquals("q4", v.get(2).question);
    }

    @Test
    public void afterOneHourOfSilenceTheConversationStartsFresh() {
        List<Turn> all = new ArrayList<>();
        all.add(new Turn("q", "a", 0));
        assertEquals(1, MemoryWindow.visible(all, 60 * MIN).size());
        assertTrue(MemoryWindow.visible(all, 60 * MIN + 1).isEmpty());
    }

    @Test
    public void pairsOlderThanOneHourAreDroppedEvenIfLaterOnesAreRecent() {
        List<Turn> all = new ArrayList<>();
        all.add(new Turn("old", "a", 0));
        all.add(new Turn("mid", "a", 50 * MIN));
        all.add(new Turn("new", "a", 100 * MIN));
        List<Turn> v = MemoryWindow.visible(all, 105 * MIN);
        assertEquals(2, v.size());
        assertEquals("mid", v.get(0).question);
        assertEquals("new", v.get(1).question);
    }

    @Test
    public void appendKeepsOnlyWhatCanStillBeSeen() {
        List<Turn> all = new ArrayList<>();
        all = MemoryWindow.append(all, new Turn("q1", "a1", 0));
        all = MemoryWindow.append(all, new Turn("q2", "a2", MIN));
        all = MemoryWindow.append(all, new Turn("q3", "a3", 2 * MIN));
        all = MemoryWindow.append(all, new Turn("q4", "a4", 3 * MIN));
        assertEquals(3, all.size());
        assertEquals("q2", all.get(0).question);
        all = MemoryWindow.append(all, new Turn("q5", "a5", 3 * MIN + 61 * MIN));
        assertEquals(1, all.size());
        assertEquals("q5", all.get(0).question);
    }
}

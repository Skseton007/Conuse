package com.conuse.accounts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.conuse.accounts.core.SlotKeys;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public class SlotKeysTest {

    @Test
    public void movesOnlyThatSlot() {
        Map<String, Object> all = new HashMap<>();
        all.put("2:500", "memory");
        all.put("consent_2:500", "yes");
        all.put("consent_pending_2:7", 5L);
        all.put("knowledge_2", "[]");
        all.put("knowledge_22", "other");
        all.put("paused_12:500", 1L);
        all.put("master", true);
        all.put("known", new HashSet<>(Arrays.asList("2:1", "12:1", "3:1")));
        all.put("quote_2", "not a slot setting");
        Map<String, Object> m = SlotKeys.move(all, 2, 1_000_000);
        assertEquals("memory", m.get("1000000:500"));
        assertEquals("yes", m.get("consent_1000000:500"));
        assertEquals(5L, m.get("consent_pending_1000000:7"));
        assertEquals("[]", m.get("knowledge_1000000"));
        assertTrue(m.containsKey("2:500"));
        assertNull(m.get("2:500"));
        assertFalse(m.containsKey("knowledge_22"));
        assertFalse(m.containsKey("paused_12:500"));
        assertFalse(m.containsKey("master"));
        assertFalse(m.containsKey("quote_2"));
        assertEquals(new HashSet<>(Arrays.asList("1000000:1", "12:1", "3:1")), m.get("known"));
    }

    @Test
    public void thereAndBackIsTheSame() {
        Map<String, Object> all = new HashMap<>();
        all.put("paused_0:9", 3L);
        Map<String, Object> there = SlotKeys.move(all, 0, 1_000_000);
        there.values().remove(null);
        Map<String, Object> back = SlotKeys.move(there, 1_000_000, 0);
        assertEquals(3L, back.get("paused_0:9"));
    }
}

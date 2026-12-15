package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class InstructionsChatTest {

    @Test
    public void parsesFullAnswer() {
        InstructionsChat.Reply r = new InstructionsChat.Reply();
        InstructionsChat.parse("Sure:\n{\"say\":\"Haan, aapka naam Seton hai. Jod dun?\",\"draft\":\"Name: Seton\",\"save\":false,\"warnings\":[\"Price has no currency\",\"\"]}", r);
        assertTrue(r.ok);
        assertEquals("Haan, aapka naam Seton hai. Jod dun?", r.say);
        assertEquals("Name: Seton", r.draft);
        assertFalse(r.save);
        assertEquals(Arrays.asList("Price has no currency"), r.warnings);
    }

    @Test
    public void saveFlag() {
        InstructionsChat.Reply r = new InstructionsChat.Reply();
        InstructionsChat.parse("{\"say\":\"Saved.\",\"draft\":\"\",\"save\":true}", r);
        assertTrue(r.ok);
        assertTrue(r.save);
        assertEquals("", r.draft);
    }

    @Test
    public void plainTextIsShownButChangesNothing() {
        InstructionsChat.Reply r = new InstructionsChat.Reply();
        InstructionsChat.parse("Aapka business kya hai?", r);
        assertTrue(r.ok);
        assertEquals("Aapka business kya hai?", r.say);
        assertEquals("", r.draft);
        assertFalse(r.save);
    }

    @Test
    public void brokenJsonIsAnError() {
        InstructionsChat.Reply r = new InstructionsChat.Reply();
        InstructionsChat.parse("{\"say\": \"x\", ", r);
        assertFalse(r.ok);
    }

    @Test
    public void promptKeepsLastThirtyTurns() {
        java.util.List<InstructionsChat.Turn> turns = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            turns.add(new InstructionsChat.Turn(i % 2 == 0, "line" + i));
        }
        String p = InstructionsChat.buildPrompt("old", "new draft", turns);
        assertTrue(p.contains("SAVED INSTRUCTIONS"));
        assertTrue(p.contains("CURRENT DRAFT (not saved yet):\nnew draft"));
        assertFalse(p.contains("line9\n"));
        assertTrue(p.contains("Owner: line10\n"));
        assertTrue(p.contains("You: line39\n"));
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.core.Consent;

import org.junit.Test;

/** AI consent answers and the "minimum text" redaction. */
public class ConsentTest {

    @Test
    public void yesAnswers() {
        for (String s : new String[]{"YES", "yes", "Yes!", "y", "ok", "Okay.", "haan", "Haan ji", "ji", "हाँ", "হ্যাঁ", "sure", "👍", "  yes  "}) {
            assertEquals(s, Consent.YES, Consent.parse(s));
        }
    }

    @Test
    public void noAnswers() {
        for (String s : new String[]{"NO", "no", "No.", "nahi", "Nahin", "नहीं", "না", "nope"}) {
            assertEquals(s, Consent.NO, Consent.parse(s));
        }
    }

    @Test
    public void stopAndOther() {
        assertEquals(Consent.STOP, Consent.parse("STOP AI"));
        assertEquals(Consent.STOP, Consent.parse("stop ai."));
        assertEquals(Consent.NONE, Consent.parse("yes what is the price"));
        assertEquals(Consent.NONE, Consent.parse("course fees kitna hai?"));
        assertEquals(Consent.NONE, Consent.parse(""));
        assertEquals(Consent.NONE, Consent.parse(null));
    }

    @Test
    public void redactsContactAndAccountNumbers() {
        String r = Consent.redact("Mail me at rahul.sharma@gmail.com or call +91 98765 43210, card 4111 1111 1111 1111");
        assertFalse(r, r.contains("gmail"));
        assertFalse(r, r.contains("98765"));
        assertFalse(r, r.contains("4111"));
        assertTrue(r, r.contains("[email]"));
        assertTrue(r, r.contains("[phone]") || r.contains("[number]"));
    }

    @Test
    public void keepsPricesAndShortNumbers() {
        assertEquals("Price is 4999 for 2 months, batch 12", Consent.redact("Price is 4999 for 2 months, batch 12"));
        assertEquals("Rs 1,500 only", Consent.redact("Rs 1,500 only"));
    }

    @Test
    public void defaultTextAsksForYesOrNo() {
        assertTrue(Consent.DEFAULT_TEXT.contains("YES"));
        assertTrue(Consent.DEFAULT_TEXT.contains("NO"));
        assertTrue(Consent.DEFAULT_TEXT.contains("AI"));
        assertTrue(Consent.DEFAULT_TEXT.contains("never to train"));
    }
}

package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.core.ContentClassifier;
import com.conuse.ai.core.ReplyParser;
import com.conuse.ai.core.SpamTracker;

import org.junit.Test;

import java.util.Arrays;

public class SafetyChecksTest {

    @Test
    public void botQuestionsAreRecognised() {
        assertTrue(ContentClassifier.isBotQuestion("Are you a bot?"));
        assertTrue(ContentClassifier.isBotQuestion("r u human"));
        assertTrue(ContentClassifier.isBotQuestion("Am I talking to a real person?"));
        assertTrue(ContentClassifier.isBotQuestion("kya aap bot ho"));
        assertTrue(ContentClassifier.isBotQuestion("tum AI ho?"));
        assertTrue(ContentClassifier.isBotQuestion("क्या आप इंसान हैं?"));
        assertFalse(ContentClassifier.isBotQuestion("What is the course fee?"));
        assertFalse(ContentClassifier.isBotQuestion("ye machine kitne ki hai"));
        assertFalse(ContentClassifier.isBotQuestion("Are you free tomorrow?"));
    }

    @Test
    public void abuseAndThreatsAreRecognised() {
        assertTrue(ContentClassifier.isAbusive("you are a bastard"));
        assertTrue(ContentClassifier.isAbusive("chutiya hai kya"));
        assertTrue(ContentClassifier.isAbusive("I will kill you"));
        assertTrue(ContentClassifier.isAbusive("maar dunga tujhe"));
        assertFalse(ContentClassifier.isAbusive("bc I was busy, what's the fee?"));
        assertFalse(ContentClassifier.isAbusive("This course is killing it"));
    }

    @Test
    public void repeatedMessagesLookLikeSpamButNotBefore() {
        SpamTracker s = new SpamTracker();
        assertFalse(s.record("1:5", "Hello!!", 0));
        assertFalse(s.record("1:5", "hello", 1000));
        assertTrue(s.record("1:5", "HELLO", 2000));
        assertFalse(s.record("1:6", "hello", 2000)); // other chat
        SpamTracker t = new SpamTracker();
        assertFalse(t.record("k", "a", 0));
        assertFalse(t.record("k", "a", SpamTracker.SAME_TEXT_WINDOW_MS + 1));
    }

    @Test
    public void replyTagsAreReadAndRemoved() {
        ReplyParser.Parsed p = ReplyParser.parse("Sure! Here is the demo [[SHARE:2]] and pay here: [[PAYMENT]]");
        assertTrue(p.payment);
        assertEquals(Arrays.asList(2), p.shares);
        assertEquals("Sure! Here is the demo and pay here: UPI abc@bank", ReplyParser.fillPayment(p.text, "UPI abc@bank"));

        ReplyParser.Parsed u = ReplyParser.parse("Fees are 999. [[UNKNOWN]]");
        assertTrue(u.unknown);
        assertEquals("Fees are 999.", u.text);

        assertTrue(ReplyParser.parse("[[ABUSE]]").abuse);
        assertTrue(ReplyParser.parse("[[botq]]").botQuestion);
        assertEquals("", ReplyParser.fillPayment(ReplyParser.parse("[[PAYMENT]]").text, null));
    }
}

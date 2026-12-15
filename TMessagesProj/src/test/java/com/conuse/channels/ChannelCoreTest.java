/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.channels.core.JobReport;
import com.conuse.channels.core.MessageBatcher;
import com.conuse.channels.core.Pacer;
import com.conuse.channels.core.TextEdit;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ChannelCoreTest {

    private static TextEdit.Options opts(String find, String replace) {
        TextEdit.Options o = new TextEdit.Options();
        o.find = find;
        o.replace = replace;
        return o;
    }

    @Test
    public void replacesWholeWordsOnly() {
        TextEdit.Result r = TextEdit.apply("cat catalog cat.", null, opts("cat", "dog"));
        assertEquals("dog catalog dog.", r.text);
        assertEquals(2, r.replacements);
    }

    @Test
    public void partialWordsWhenWholeWordOff() {
        TextEdit.Options o = opts("cat", "dog");
        o.wholeWord = false;
        assertEquals("dog dogalog", TextEdit.apply("cat catalog", null, o).text);
    }

    @Test
    public void caseRules() {
        assertEquals("x x", TextEdit.apply("Join JOIN", null, opts("join", "x")).text);
        TextEdit.Options o = opts("join", "x");
        o.matchCase = true;
        assertEquals("Join JOIN", TextEdit.apply("Join JOIN", null, o).text);
        assertFalse(TextEdit.apply("Join JOIN", null, o).changed());
    }

    @Test
    public void usernameIsCaseInsensitiveAndWhole() {
        TextEdit.Options o = opts("@OldName", "@NewName");
        o.matchCase = true;
        o.wholeWord = false;
        TextEdit.Result r = TextEdit.apply("Contact @oldname or @oldname_bot", null, o);
        assertEquals("Contact @NewName or @oldname_bot", r.text);
    }

    @Test
    public void spansMoveWithEdits() {
        // "Hi @old, see link" : bold "Hi", mention "@old", link "link"
        String text = "Hi @old, see link";
        List<TextEdit.Span> spans = new ArrayList<>();
        spans.add(new TextEdit.Span(0, 2, "bold"));
        spans.add(new TextEdit.Span(3, 4, "mention"));
        spans.add(new TextEdit.Span(13, 4, "link"));
        TextEdit.Result r = TextEdit.apply(text, spans, opts("@old", "@brandnew"));
        assertEquals("Hi @brandnew, see link", r.text);
        assertEquals(3, r.spans.size());
        assertEquals(0, r.spans.get(0).offset);
        assertEquals(2, r.spans.get(0).length);
        assertEquals("@brandnew", r.text.substring(r.spans.get(1).offset, r.spans.get(1).offset + r.spans.get(1).length));
        assertEquals("link", r.text.substring(r.spans.get(2).offset, r.spans.get(2).offset + r.spans.get(2).length));
    }

    @Test
    public void spanAroundEditGrowsAndRemovedTextDropsSpan() {
        String text = "Buy now at shop today";
        List<TextEdit.Span> spans = new ArrayList<>();
        spans.add(new TextEdit.Span(4, 11, "bold")); // "now at shop"
        spans.add(new TextEdit.Span(11, 4, "italic")); // "shop"
        TextEdit.Result r = TextEdit.apply(text, spans, opts("shop", ""));
        assertEquals("Buy now at  today", r.text);
        assertEquals(1, r.spans.size());
        assertEquals("bold", r.spans.get(0).tag);
        assertEquals(7, r.spans.get(0).length); // "now at "
    }

    @Test
    public void footerAddedOnce() {
        TextEdit.Options o = opts("", "");
        o.footer = "Join @mychannel";
        TextEdit.Result r = TextEdit.apply("Lesson 1", null, o);
        assertEquals("Lesson 1\n\nJoin @mychannel", r.text);
        assertTrue(r.footerAdded);
        TextEdit.Result again = TextEdit.apply(r.text, null, o);
        assertFalse(again.changed());
        assertEquals("Join @mychannel", TextEdit.apply("", null, o).text);
    }

    @Test
    public void tooLong() {
        assertTrue(TextEdit.tooLong("abcdef", 5));
        assertFalse(TextEdit.tooLong("abcde", 5));
    }

    @Test
    public void floodWaitParsing() {
        assertEquals(23, Pacer.floodSeconds("FLOOD_WAIT_23"));
        assertEquals(5, Pacer.floodSeconds("FLOOD_PREMIUM_WAIT_5"));
        assertEquals(10, Pacer.floodSeconds("SLOWMODE_WAIT_10"));
        assertEquals(-1, Pacer.floodSeconds("MESSAGE_ID_INVALID"));
        assertEquals(-1, Pacer.floodSeconds(null));
        assertEquals(Pacer.Kind.FLOOD_WAIT, Pacer.classify(420, "FLOOD_WAIT_3"));
        assertEquals(Pacer.Kind.NETWORK, Pacer.classify(-1000, null));
        assertEquals(Pacer.Kind.FATAL, Pacer.classify(400, "CHAT_ADMIN_REQUIRED"));
        assertEquals(Pacer.Kind.FAILED, Pacer.classify(400, "MESSAGE_EDIT_TIME_EXPIRED"));
        assertEquals(Pacer.Kind.NONE, Pacer.classify(0, null));
    }

    @Test
    public void pacerSlowsDownAfterFloodWait() {
        Pacer p = new Pacer(1000, 1);
        long d = p.nextDelay();
        assertTrue(d >= 1000 && d <= 1300);
        assertEquals(32_000, p.onFloodWait(30));
        assertEquals(1500, p.gapMs());
        for (int i = 0; i < 20; i++) {
            p.onFloodWait(1);
        }
        assertEquals(Pacer.MAX_GAP_MS, p.gapMs());
        assertTrue(new Pacer(10, 1).gapMs() >= Pacer.MIN_GAP_MS);
    }

    @Test
    public void batchesKeepAlbumsTogetherOldestFirst() {
        List<MessageBatcher.Post> posts = Arrays.asList(
                new MessageBatcher.Post(9, 0),
                new MessageBatcher.Post(3, 77), new MessageBatcher.Post(4, 77), new MessageBatcher.Post(5, 77),
                new MessageBatcher.Post(1, 0), new MessageBatcher.Post(2, 0),
                new MessageBatcher.Post(6, 0));
        List<List<Integer>> b = MessageBatcher.batches(posts, 3);
        assertEquals(Arrays.asList(1, 2), b.get(0));
        assertEquals(Arrays.asList(3, 4, 5), b.get(1));
        assertEquals(Arrays.asList(6, 9), b.get(2));
        assertEquals(1, MessageBatcher.albums(posts));
        // an album longer than the batch size stays whole
        List<MessageBatcher.Post> big = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            big.add(new MessageBatcher.Post(i, 5));
        }
        assertEquals(1, MessageBatcher.batches(big, 2).size());
    }

    @Test
    public void reportCountsAndJsonRoundTrip() {
        JobReport r = new JobReport();
        r.title = "Bulk edit";
        r.ok();
        r.ok();
        r.same("Already up to date");
        r.fail("Too old to edit");
        r.fail("Too old to edit", 2);
        assertEquals(6, r.total());
        assertEquals(3, (int) r.reasons.get("Too old to edit"));
        JobReport back = JobReport.fromJson(r.toJson());
        assertEquals(2, back.changed);
        assertEquals(1, back.unchanged);
        assertEquals(3, back.failed);
        assertEquals("Bulk edit", back.title);
        assertTrue(back.toText().contains("Too old to edit — 3"));
    }
}

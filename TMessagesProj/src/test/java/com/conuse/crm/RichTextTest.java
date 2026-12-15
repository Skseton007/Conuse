/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.conuse.crm.core.NameFill;
import com.conuse.crm.core.RichText;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class RichTextTest {

    private static RichText.Ent ent(int type, int off, int len) {
        return new RichText.Ent(type, off, len);
    }

    private static String desc(RichText.Doc d) {
        StringBuilder b = new StringBuilder(d.text);
        for (RichText.Ent e : d.ents) {
            b.append(" |").append(e.type).append('@').append(e.offset).append('+').append(e.length);
            if (e.url != null) {
                b.append(' ').append(e.url);
            }
            if (e.lang != null) {
                b.append(' ').append(e.lang);
            }
            if (e.docId != 0) {
                b.append(' ').append(e.docId);
            }
            if (e.collapsed) {
                b.append(" c");
            }
        }
        return b.toString();
    }

    @Test
    public void plainTextIsEscapedAndRestored() {
        String t = "Price <500> & \"offer\" ji";
        String m = RichText.escape(t);
        assertEquals("Price &lt;500&gt; &amp; \"offer\" ji", m);
        assertEquals(t, RichText.plain(m));
        assertEquals(m, RichText.toMarkup(t, null));
    }

    @Test
    public void roundTripAllKinds() {
        String text = "Hello Rahul, see course here. code\nQuote line";
        List<RichText.Ent> ents = new ArrayList<>();
        ents.add(ent(RichText.BOLD, 6, 5));
        ents.add(ent(RichText.ITALIC, 0, 11));
        RichText.Ent link = ent(RichText.LINK, 17, 6);
        link.url = "https://example.com/?a=1&b=\"2\"";
        ents.add(link);
        RichText.Ent pre = ent(RichText.PRE, 29, 4);
        pre.lang = "java";
        ents.add(pre);
        RichText.Ent q = ent(RichText.QUOTE, 34, 10);
        q.collapsed = true;
        ents.add(q);
        RichText.Ent emoji = ent(RichText.EMOJI, 0, 5);
        emoji.docId = 5368324170671202286L;
        ents.add(emoji);
        ents.add(ent(RichText.SPOILER, 24, 4));
        ents.add(ent(RichText.UNDERLINE, 12, 3));
        ents.add(ent(RichText.STRIKE, 12, 3));
        ents.add(ent(RichText.CODE, 24, 4));
        String m = RichText.toMarkup(text, ents);
        RichText.Doc d = RichText.parse(m);
        assertEquals(text, d.text);
        assertEquals(10, d.ents.size());
        String s = desc(d);
        assertTrue(s, s.contains("|1@6+5"));
        assertTrue(s, s.contains("|2@0+11"));
        assertTrue(s, s.contains("|9@17+6 https://example.com/?a=1&b=\"2\""));
        assertTrue(s, s.contains("|7@29+4 java"));
        assertTrue(s, s.contains("|8@34+10 c"));
        assertTrue(s, s.contains("|10@0+5 5368324170671202286"));
        assertTrue(s, s.contains("|5@24+4"));
        assertTrue(s, s.contains("|6@24+4"));
        assertTrue(s, s.contains("|3@12+3"));
        assertTrue(s, s.contains("|4@12+3"));
    }

    @Test
    public void overlappingRangesSurvive() {
        String text = "abcdef";
        List<RichText.Ent> ents = new ArrayList<>();
        ents.add(ent(RichText.BOLD, 0, 4));
        ents.add(ent(RichText.ITALIC, 2, 4));
        String m = RichText.toMarkup(text, ents);
        assertEquals("<b>ab<i>cd</b>ef</i>", m);
        assertEquals("abcdef |1@0+4 |2@2+4", desc(RichText.parse(m)));
    }

    @Test
    public void nameFillKeepsFormatting() {
        String m = "Namaste <b>{name}</b> ji 🙏\n<quote>Tell me which <code>course</code> you want.</quote>";
        RichText.Doc d = RichText.parse(NameFill.fill(m, "Juned", "Juned Junnu", ""));
        assertEquals("Namaste Juned ji 🙏\nTell me which course you want.", d.text);
        assertEquals("Namaste Juned ji 🙏\nTell me which course you want. |1@8+5 |8@20+30 |6@34+6", desc(d));
        // empty name: no empty bold left behind
        RichText.Doc e = RichText.parse(NameFill.fill("Hi <b>{name}</b>, welcome", "", "", ""));
        assertEquals("Hi, welcome", e.text.replace("  ", " ").replace(" ,", ","));
        for (RichText.Ent x : e.ents) {
            assertTrue(x.length > 0);
        }
    }

    @Test
    public void lenientParsing() {
        assertEquals("a < b <x> c", RichText.parse("a < b <x> c").text);
        assertEquals("AT&T &copy;", RichText.parse("AT&T &copy;").text);
        assertEquals("open end |1@5+3", desc(RichText.parse("open <b>end")));
        assertEquals("x", RichText.parse("</b>x").text);
        assertEquals("link", desc(RichText.parse("<a>link</a>"))); // link without address is dropped
    }

    @Test
    public void trimMovesFormatting() {
        assertEquals("<b>Hi</b> there", RichText.trim("  <b> Hi</b> there \n"));
    }
}

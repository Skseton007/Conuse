/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A formatted message kept as one string, so {name} can be filled in by {@link NameFill} without
 * breaking the formatting: text with small tags, e.g. {@code Namaste <b>{name}</b> ji}.
 * Tags: b, i, u, s, spoiler, code, pre (lang), quote (collapsed), a (href), emoji (id).
 * {@code & < > "} in the text are written as {@code &amp; &lt; &gt; &quot;}. Tags may overlap
 * (each kind is matched on its own), and a '<' that is not one of these tags is kept as text.
 * Offsets are UTF-16 units, like Telegram's message entities.
 */
public final class RichText {

    public static final int BOLD = 1, ITALIC = 2, UNDERLINE = 3, STRIKE = 4, SPOILER = 5, CODE = 6, PRE = 7, QUOTE = 8, LINK = 9, EMOJI = 10;
    private static final String[] TAGS = {null, "b", "i", "u", "s", "spoiler", "code", "pre", "quote", "a", "emoji"};

    public static final class Ent {
        public int type, offset, length;
        public String url; // LINK
        public String lang; // PRE
        public long docId; // EMOJI
        public boolean collapsed; // QUOTE

        public Ent() {
        }

        public Ent(int type, int offset, int length) {
            this.type = type;
            this.offset = offset;
            this.length = length;
        }
    }

    public static final class Doc {
        public final String text;
        public final List<Ent> ents;

        Doc(String text, List<Ent> ents) {
            this.text = text;
            this.ents = ents;
        }
    }

    private RichText() {
    }

    /** Plain text as markup (no formatting). */
    public static String escape(String plain) {
        if (plain == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(plain.length() + 8);
        for (int i = 0; i < plain.length(); i++) {
            char ch = plain.charAt(i);
            switch (ch) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                default: b.append(ch);
            }
        }
        return b.toString();
    }

    private static String escAttr(String s) {
        return escape(s).replace("\"", "&quot;");
    }

    /** Text + formatting → markup. Entities outside the text or empty are left out. */
    public static String toMarkup(String text, List<Ent> ents) {
        if (text == null) {
            text = "";
        }
        int n = text.length();
        List<int[]> ev = new ArrayList<>(); // {pos, 0=close/1=open, index}
        List<Ent> list = new ArrayList<>();
        if (ents != null) {
            for (Ent e : ents) {
                if (e == null || e.type < 1 || e.type >= TAGS.length) {
                    continue;
                }
                int s = Math.max(0, e.offset), end = Math.min(n, e.offset + e.length);
                if (end <= s) {
                    continue;
                }
                Ent c = copy(e);
                c.offset = s;
                c.length = end - s;
                list.add(c);
            }
        }
        for (int i = 0; i < list.size(); i++) {
            Ent e = list.get(i);
            ev.add(new int[]{e.offset, 1, i});
            ev.add(new int[]{e.offset + e.length, 0, i});
        }
        // same place: closes first (last opened closes first), then opens (longest first)
        Collections.sort(ev, (a, b) -> {
            if (a[0] != b[0]) {
                return Integer.compare(a[0], b[0]);
            }
            if (a[1] != b[1]) {
                return Integer.compare(a[1], b[1]);
            }
            Ent ea = list.get(a[2]), eb = list.get(b[2]);
            if (a[1] == 0) {
                int c = Integer.compare(eb.offset, ea.offset);
                return c != 0 ? c : Integer.compare(b[2], a[2]);
            }
            int c = Integer.compare(eb.length, ea.length);
            return c != 0 ? c : Integer.compare(a[2], b[2]);
        });
        StringBuilder out = new StringBuilder(n + list.size() * 8);
        int pos = 0;
        for (int[] e : ev) {
            if (e[0] > pos) {
                out.append(escape(text.substring(pos, e[0])));
                pos = e[0];
            }
            Ent en = list.get(e[2]);
            String tag = TAGS[en.type];
            if (e[1] == 0) {
                out.append("</").append(tag).append('>');
            } else {
                out.append('<').append(tag);
                if (en.type == LINK) {
                    out.append(" href=\"").append(escAttr(en.url == null ? "" : en.url)).append('"');
                } else if (en.type == EMOJI) {
                    out.append(" id=\"").append(en.docId).append('"');
                } else if (en.type == PRE && en.lang != null && !en.lang.isEmpty()) {
                    out.append(" lang=\"").append(escAttr(en.lang)).append('"');
                } else if (en.type == QUOTE && en.collapsed) {
                    out.append(" collapsed");
                }
                out.append('>');
            }
        }
        if (pos < n) {
            out.append(escape(text.substring(pos)));
        }
        return out.toString();
    }

    private static final Pattern TAG = Pattern.compile("<(/?)(b|i|u|s|spoiler|code|pre|quote|a|emoji)((?:\\s+[a-z]+(?:=\"[^\"]*\")?)*)\\s*>");
    private static final Pattern ATTR = Pattern.compile("([a-z]+)(?:=\"([^\"]*)\")?");

    /** Markup → text + formatting. Never fails: anything it does not know stays as text. */
    public static Doc parse(String markup) {
        StringBuilder text = new StringBuilder();
        List<Ent> ents = new ArrayList<>();
        if (markup == null) {
            return new Doc("", ents);
        }
        @SuppressWarnings("unchecked")
        List<Ent>[] open = new List[TAGS.length];
        Matcher m = TAG.matcher(markup);
        int i = 0, n = markup.length();
        while (i < n) {
            char ch = markup.charAt(i);
            if (ch == '<' && m.find(i) && m.start() == i) {
                int type = typeOf(m.group(2));
                if (m.group(1).isEmpty()) {
                    Ent e = new Ent(type, text.length(), 0);
                    Matcher a = ATTR.matcher(m.group(3));
                    while (a.find()) {
                        String k = a.group(1), v = a.group(2) == null ? "" : unescape(a.group(2));
                        if ("href".equals(k)) {
                            e.url = v;
                        } else if ("lang".equals(k)) {
                            e.lang = v;
                        } else if ("id".equals(k)) {
                            try {
                                e.docId = Long.parseLong(v.trim());
                            } catch (NumberFormatException ignore) {
                            }
                        } else if ("collapsed".equals(k)) {
                            e.collapsed = true;
                        }
                    }
                    if (open[type] == null) {
                        open[type] = new ArrayList<>();
                    }
                    open[type].add(e);
                } else if (open[type] != null && !open[type].isEmpty()) {
                    Ent e = open[type].remove(open[type].size() - 1);
                    e.length = text.length() - e.offset;
                    add(ents, e);
                }
                i = m.end();
            } else if (ch == '&') {
                int semi = markup.indexOf(';', i);
                String name = semi > i && semi - i <= 5 ? markup.substring(i + 1, semi) : "";
                String rep = "amp".equals(name) ? "&" : "lt".equals(name) ? "<" : "gt".equals(name) ? ">" : "quot".equals(name) ? "\"" : null;
                if (rep != null) {
                    text.append(rep);
                    i = semi + 1;
                } else {
                    text.append(ch);
                    i++;
                }
            } else {
                text.append(ch);
                i++;
            }
        }
        for (List<Ent> l : open) { // not closed: up to the end
            if (l != null) {
                for (Ent e : l) {
                    e.length = text.length() - e.offset;
                    add(ents, e);
                }
            }
        }
        Collections.sort(ents, (a, b) -> a.offset != b.offset ? Integer.compare(a.offset, b.offset) : Integer.compare(b.length, a.length));
        return new Doc(text.toString(), ents);
    }

    /** Markup without its tags (what a person reads). */
    public static String plain(String markup) {
        return parse(markup).text;
    }

    /** Markup → the same markup with text trimmed at both ends (formatting moved with it). */
    public static String trim(String markup) {
        Doc d = parse(markup);
        String t = d.text;
        int s = 0, e = t.length();
        while (s < e && Character.isWhitespace(t.charAt(s))) {
            s++;
        }
        while (e > s && Character.isWhitespace(t.charAt(e - 1))) {
            e--;
        }
        List<Ent> out = new ArrayList<>();
        for (Ent x : d.ents) {
            int a = Math.max(s, x.offset), b = Math.min(e, x.offset + x.length);
            if (b > a) {
                Ent c = copy(x);
                c.offset = a - s;
                c.length = b - a;
                out.add(c);
            }
        }
        return toMarkup(t.substring(s, e), out);
    }

    private static void add(List<Ent> ents, Ent e) {
        if (e.length > 0 && (e.type != LINK || (e.url != null && !e.url.trim().isEmpty())) && (e.type != EMOJI || e.docId != 0)) {
            ents.add(e);
        }
    }

    private static int typeOf(String tag) {
        for (int t = 1; t < TAGS.length; t++) {
            if (TAGS[t].equals(tag)) {
                return t;
            }
        }
        return BOLD;
    }

    private static String unescape(String s) {
        return s.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    private static Ent copy(Ent e) {
        Ent c = new Ent(e.type, e.offset, e.length);
        c.url = e.url;
        c.lang = e.lang;
        c.docId = e.docId;
        c.collapsed = e.collapsed;
        return c;
    }
}

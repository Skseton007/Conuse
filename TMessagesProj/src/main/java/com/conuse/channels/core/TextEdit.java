/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Find-and-replace plus "add a footer" for one post, keeping formatting spans (Telegram message
 * entities: bold, links, mentions…) in the right place. Offsets are UTF-16 units, the same as
 * Java string indices and Telegram entity offsets. Pure Java, unit-tested.
 */
public final class TextEdit {

    /** One formatting span. {@code tag} is the caller's own object (e.g. the Telegram entity). */
    public static final class Span {
        public int offset;
        public int length;
        public final Object tag;

        public Span(int offset, int length, Object tag) {
            this.offset = offset;
            this.length = length;
            this.tag = tag;
        }
    }

    public static final class Options {
        /** Text to find; empty = no replace. A leading '@' means a username (always case-insensitive, whole word). */
        public String find = "";
        public String replace = "";
        public boolean matchCase;
        public boolean wholeWord = true;
        /** Line added at the end of every post (once); empty = none. */
        public String footer = "";
    }

    public static final class Result {
        public String text;
        public List<Span> spans = new ArrayList<>();
        public int replacements;
        public boolean footerAdded;

        public boolean changed() {
            return replacements > 0 || footerAdded;
        }
    }

    private static final class Edit {
        final int start;
        final int end;
        final int newStart;
        final int newLength;

        Edit(int start, int end, int newStart, int newLength) {
            this.start = start;
            this.end = end;
            this.newStart = newStart;
            this.newLength = newLength;
        }
    }

    private TextEdit() {
    }

    public static Result apply(String text, List<Span> spans, Options o) {
        if (text == null) {
            text = "";
        }
        Result r = new Result();
        List<Edit> edits = new ArrayList<>();
        String find = o.find == null ? "" : o.find;
        String out = text;
        if (!find.isEmpty()) {
            boolean username = find.startsWith("@");
            boolean ignoreCase = username || !o.matchCase;
            boolean whole = username || o.wholeWord;
            String hay = ignoreCase ? text.toLowerCase(Locale.ROOT) : text;
            String needle = ignoreCase ? find.toLowerCase(Locale.ROOT) : find;
            // toLowerCase(ROOT) can change length for a few exotic characters; fall back to exact match then
            if (hay.length() != text.length()) {
                hay = text;
                needle = find;
            }
            String repl = o.replace == null ? "" : o.replace;
            StringBuilder sb = new StringBuilder(text.length() + 16);
            int from = 0;
            int shift = 0;
            while (true) {
                int at = hay.indexOf(needle, from);
                if (at < 0) {
                    break;
                }
                int end = at + needle.length();
                if (whole && !(isBoundary(text, at - 1) && isBoundary(text, end))) {
                    from = at + 1;
                    continue;
                }
                sb.append(text, sbLength(sb, shift, text), at);
                edits.add(new Edit(at, end, at + shift, repl.length()));
                sb.append(repl);
                shift += repl.length() - needle.length();
                from = end;
                r.replacements++;
            }
            if (r.replacements > 0) {
                Edit last = edits.get(edits.size() - 1);
                sb.append(text, last.end, text.length());
                out = sb.toString();
            }
        }
        // move the spans
        if (spans != null) {
            for (Span s : spans) {
                int start = mapStart(edits, s.offset);
                int end = mapEnd(edits, s.offset + s.length);
                if (end > start) {
                    r.spans.add(new Span(start, end - start, s.tag));
                }
            }
        }
        String footer = o.footer == null ? "" : o.footer.trim();
        if (!footer.isEmpty() && !out.trim().endsWith(footer)) {
            out = out.isEmpty() ? footer : out + "\n\n" + footer;
            r.footerAdded = true;
        }
        r.text = out;
        return r;
    }

    /** Where the copy of {@code text} should continue from (end of the last edit, or 0). */
    private static int sbLength(StringBuilder sb, int shift, String text) {
        // sb holds text[0, pos) with edits applied, so pos = sb.length() - shift
        return sb.length() - shift;
    }

    private static boolean isBoundary(String text, int index) {
        if (index < 0 || index >= text.length()) {
            return true;
        }
        char c = text.charAt(index);
        return !(Character.isLetterOrDigit(c) || c == '_');
    }

    static int mapStart(List<Edit> edits, int p) {
        int shift = 0;
        for (Edit e : edits) {
            if (e.end <= p && e.start < p) {
                shift += e.newLength - (e.end - e.start);
            } else if (e.start <= p && p < e.end) {
                return e.newStart;
            } else {
                break;
            }
        }
        return p + shift;
    }

    static int mapEnd(List<Edit> edits, int p) {
        int shift = 0;
        for (Edit e : edits) {
            if (e.end <= p) {
                shift += e.newLength - (e.end - e.start);
            } else if (e.start < p) {
                return e.newStart + e.newLength;
            } else {
                break;
            }
        }
        return p + shift;
    }

    /** True when the post is longer than Telegram allows. */
    public static boolean tooLong(String text, int limit) {
        return text != null && limit > 0 && text.length() > limit;
    }
}

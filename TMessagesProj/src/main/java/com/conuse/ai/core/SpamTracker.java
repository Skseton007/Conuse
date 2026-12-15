/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Spots spam-like behaviour per chat: the same text sent again and again, or a flood of messages.
 * It only reports; the engine flags the chat and never blocks anyone.
 */
public final class SpamTracker {

    public static final int SAME_TEXT_LIMIT = 3;        // 3rd identical message in the window = spam
    public static final long SAME_TEXT_WINDOW_MS = 10 * 60 * 1000L;
    public static final int FLOOD_LIMIT = 15;           // 15 messages ...
    public static final long FLOOD_WINDOW_MS = 2 * 60 * 1000L; // ... within 2 minutes

    private static final class Entry {
        final String text;
        final long time;

        Entry(String text, long time) {
            this.text = text;
            this.time = time;
        }
    }

    private final Map<String, Deque<Entry>> history = new HashMap<>();

    /** Records a message and returns true when the chat now looks like spam. */
    public synchronized boolean record(String key, String text, long now) {
        Deque<Entry> list = history.get(key);
        if (list == null) {
            list = new ArrayDeque<>();
            history.put(key, list);
        }
        long horizon = Math.max(SAME_TEXT_WINDOW_MS, FLOOD_WINDOW_MS);
        while (!list.isEmpty() && now - list.peekFirst().time > horizon) {
            list.pollFirst();
        }
        String norm = normalize(text);
        list.addLast(new Entry(norm, now));

        int recent = 0;
        int same = 0;
        Iterator<Entry> it = list.descendingIterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (now - e.time <= FLOOD_WINDOW_MS) {
                recent++;
            }
            if (!norm.isEmpty() && now - e.time <= SAME_TEXT_WINDOW_MS && e.text.equals(norm)) {
                same++;
            }
        }
        return recent >= FLOOD_LIMIT || same >= SAME_TEXT_LIMIT;
    }

    public synchronized void clear(String key) {
        history.remove(key);
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replaceAll("[!?.]+$", "").trim();
    }
}

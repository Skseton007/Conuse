/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Replies and tokens per key, bucketed by day, so the screen can show today / this week (Monday
 * to today) / total. No balance is shown or fetched. Pure Java apart from the clock passed in.
 */
public final class UsageBook {

    /** [replies, inputTokens, outputTokens] */
    public static final class Counts {
        public long replies;
        public long input;
        public long output;

        void add(long r, long i, long o) {
            replies += r;
            input += i;
            output += o;
        }

        void add(Counts c) {
            add(c.replies, c.input, c.output);
        }
    }

    public static final class Summary {
        public final Counts today = new Counts();
        public final Counts week = new Counts();
        public final Counts total = new Counts();

        public void add(Summary s) {
            today.add(s.today);
            week.add(s.week);
            total.add(s.total);
        }
    }

    final Map<Integer, Counts> days = new HashMap<>();
    final Counts total = new Counts();

    public static int dayKey(long timeMs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(timeMs);
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
    }

    /** Day keys from Monday of this week up to today. */
    static int[] weekKeys(long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        int dow = c.get(Calendar.DAY_OF_WEEK); // Sunday = 1
        int sinceMonday = (dow + 5) % 7;
        int[] keys = new int[sinceMonday + 1];
        for (int i = 0; i <= sinceMonday; i++) {
            keys[i] = dayKey(c.getTimeInMillis());
            c.add(Calendar.DAY_OF_MONTH, -1);
        }
        return keys;
    }

    public void record(long now, long replies, long input, long output) {
        int key = dayKey(now);
        Counts c = days.get(key);
        if (c == null) {
            c = new Counts();
            days.put(key, c);
        }
        c.add(replies, input, output);
        total.add(replies, input, output);
        prune(now);
    }

    private void prune(long now) {
        int oldest = dayKey(now - 14L * 24 * 3600 * 1000);
        Iterator<Integer> it = days.keySet().iterator();
        while (it.hasNext()) {
            if (it.next() < oldest) {
                it.remove();
            }
        }
    }

    public Summary summary(long now) {
        Summary s = new Summary();
        Counts today = days.get(dayKey(now));
        if (today != null) {
            s.today.add(today);
        }
        for (int k : weekKeys(now)) {
            Counts c = days.get(k);
            if (c != null) {
                s.week.add(c);
            }
        }
        s.total.add(total);
        return s;
    }
}

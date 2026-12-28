/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which posts go together in one forward request: at most 100, oldest first, albums never split.
 * Telegram keeps "reply to" only between posts of the same request, so a post that answers one of an
 * earlier request goes in a request of its own that names the new copy. Pure.
 */
public final class ForwardPlan {

    public static final int MAX = 100;

    public static final class Item {
        public final int id;
        public final long groupedId;
        /** The post in the same chat this one answers, else 0. */
        public final int replyTo;

        public Item(int id, long groupedId, int replyTo) {
            this.id = id;
            this.groupedId = groupedId;
            this.replyTo = replyTo;
        }
    }

    public static final class Step {
        public final List<Integer> ids;
        /** Source id of the answered post (sent in an earlier step), else 0. */
        public final int replyTo;

        public Step(List<Integer> ids, int replyTo) {
            this.ids = ids;
            this.replyTo = replyTo;
        }
    }

    private ForwardPlan() {
    }

    /** {@code items} must be sorted by id. */
    public static List<Step> steps(List<Item> items) {
        Set<Integer> all = new HashSet<>();
        for (Item item : items) {
            all.add(item.id);
        }
        List<Step> out = new ArrayList<>();
        List<Integer> now = new ArrayList<>();
        Set<Integer> inNow = new HashSet<>();
        int i = 0;
        while (i < items.size()) {
            int end = i + 1;
            long group = items.get(i).groupedId;
            while (group != 0 && end < items.size() && items.get(end).groupedId == group) {
                end++;
            }
            List<Integer> post = new ArrayList<>();
            int reply = 0;
            for (int k = i; k < end; k++) {
                Item item = items.get(k);
                post.add(item.id);
                if (reply == 0 && all.contains(item.replyTo)) {
                    reply = item.replyTo;
                }
            }
            i = end;
            if (now.size() + post.size() > MAX) {
                flush(out, now, inNow);
            }
            if (reply != 0 && !inNow.contains(reply) && !post.contains(reply)) {
                flush(out, now, inNow);
                out.add(new Step(post, reply));
                continue;
            }
            now.addAll(post);
            inNow.addAll(post);
        }
        flush(out, now, inNow);
        return out;
    }

    private static void flush(List<Step> out, List<Integer> now, Set<Integer> inNow) {
        if (!now.isEmpty()) {
            out.add(new Step(new ArrayList<>(now), 0));
        }
        now.clear();
        inNow.clear();
    }

    /** The answered posts that a later step needs the new number of. */
    public static Set<Integer> neededReplies(List<Step> steps) {
        Set<Integer> out = new HashSet<>();
        for (Step step : steps) {
            if (step.replyTo != 0) {
                out.add(step.replyTo);
            }
        }
        return out;
    }
}

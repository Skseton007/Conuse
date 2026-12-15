/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Splits posts into copy batches, oldest first, never cutting an album (posts sharing a
 * grouped id) in two, so albums arrive as albums. Pure Java, unit-tested.
 */
public final class MessageBatcher {

    public static final class Post implements Comparable<Post> {
        public final int id;
        public final long groupedId;

        public Post(int id, long groupedId) {
            this.id = id;
            this.groupedId = groupedId;
        }

        @Override
        public int compareTo(Post o) {
            return Integer.compare(id, o.id);
        }
    }

    private MessageBatcher() {
    }

    /** Batches of message ids, each at most {@code max} long unless one album alone is longer. */
    public static List<List<Integer>> batches(List<Post> posts, int max) {
        List<Post> sorted = new ArrayList<>(posts);
        Collections.sort(sorted);
        // group into units: an album or a single post
        List<List<Integer>> units = new ArrayList<>();
        long lastGroup = 0;
        for (Post p : sorted) {
            if (p.groupedId != 0 && p.groupedId == lastGroup && !units.isEmpty()) {
                units.get(units.size() - 1).add(p.id);
            } else {
                List<Integer> u = new ArrayList<>();
                u.add(p.id);
                units.add(u);
            }
            lastGroup = p.groupedId;
        }
        List<List<Integer>> out = new ArrayList<>();
        List<Integer> cur = new ArrayList<>();
        for (List<Integer> u : units) {
            if (!cur.isEmpty() && cur.size() + u.size() > max) {
                out.add(cur);
                cur = new ArrayList<>();
            }
            cur.addAll(u);
        }
        if (!cur.isEmpty()) {
            out.add(cur);
        }
        return out;
    }

    /** Count of albums (groups with 2+ posts). */
    public static int albums(List<Post> posts) {
        List<Post> sorted = new ArrayList<>(posts);
        Collections.sort(sorted);
        int albums = 0;
        long last = 0;
        int run = 0;
        for (Post p : sorted) {
            if (p.groupedId != 0 && p.groupedId == last) {
                run++;
                if (run == 2) {
                    albums++;
                }
            } else {
                run = 1;
            }
            last = p.groupedId;
        }
        return albums;
    }
}

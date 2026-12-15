/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Orders saved bookmarks so every folder comes before what it holds (pure). */
public final class BookmarkTree {

    public static class Node {
        public final long id;
        public final long parent;

        public Node(long id, long parent) {
            this.id = id;
            this.parent = parent;
        }
    }

    private BookmarkTree() {
    }

    /**
     * Parents first. An entry whose folder is missing (or that sits in a loop) is moved to the top level:
     * its parent is reported as 0 in {@code topLevel}.
     */
    public static <T extends Node> List<T> parentsFirst(List<T> all, Set<Long> topLevel) {
        Map<Long, List<T>> children = new HashMap<>();
        Set<Long> ids = new HashSet<>();
        for (T n : all) {
            ids.add(n.id);
        }
        List<T> roots = new ArrayList<>();
        for (T n : all) {
            if (n.parent == 0 || !ids.contains(n.parent) || n.parent == n.id) {
                roots.add(n);
                if (n.parent != 0) topLevel.add(n.id);
            } else {
                children.computeIfAbsent(n.parent, k -> new ArrayList<>()).add(n);
            }
        }
        List<T> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        List<T> queue = new ArrayList<>(roots);
        for (int i = 0; i < queue.size(); i++) {
            T n = queue.get(i);
            if (!seen.add(n.id)) continue;
            out.add(n);
            List<T> c = children.get(n.id);
            if (c != null) queue.addAll(c);
        }
        // whatever was never reached hangs in a loop of folders: put it at the top
        for (T n : all) {
            if (!seen.contains(n.id)) {
                seen.add(n.id);
                topLevel.add(n.id);
                out.add(n);
            }
        }
        return out;
    }
}

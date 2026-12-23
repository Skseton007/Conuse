package com.conuse.accounts.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Settings that belong to one ID are stored by its slot number ("2:12345", "paused_2:12345", "knowledge_2",
 * or a set with "2:12345" inside). When an ID moves to another slot these keys move with it. Pure, unit-tested.
 */
public final class SlotKeys {

    private static final String[] PER_SLOT = {"allowed_channels_", "knowledge_", "pay_peer_", "pay_msg_", "pay_label_"};

    private SlotKeys() {
    }

    /** What to write to move everything of one slot; a null value = remove that key. */
    public static Map<String, Object> move(Map<String, ?> all, int from, int to) {
        Map<String, Object> out = new HashMap<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            String key = e.getKey();
            String moved = key(key, from, to);
            Object value = e.getValue();
            if (value instanceof Set) {
                Set<String> set = new HashSet<>();
                boolean changed = false;
                for (Object o : (Set<?>) value) {
                    String s = String.valueOf(o);
                    String m = s.startsWith(from + ":") ? to + s.substring(s.indexOf(':')) : s;
                    changed |= !m.equals(s);
                    set.add(m);
                }
                if (changed || moved != null) {
                    out.put(moved == null ? key : moved, set);
                }
            } else if (moved != null) {
                out.put(moved, value);
            }
            if (moved != null) {
                out.put(key, null);
            }
        }
        return out;
    }

    /** The key's new name, or null when it does not belong to that slot. */
    static String key(String key, int from, int to) {
        for (String p : PER_SLOT) {
            if (key.equals(p + from)) {
                return p + to;
            }
        }
        int colon = key.indexOf(':');
        if (colon <= 0 || colon == key.length() - 1) {
            return null;
        }
        for (int i = colon + 1; i < key.length(); i++) {
            if (!Character.isDigit(key.charAt(i))) {
                return null;
            }
        }
        int start = key.lastIndexOf('_', colon) + 1;
        return key.substring(start, colon).equals(String.valueOf(from)) ? key.substring(0, start) + to + key.substring(colon) : null;
    }
}

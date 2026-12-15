/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides which AI keys to try, in which order, for one request.
 *
 * <b>Default mode</b> (one enabled key is marked default): the sequence is default, then the other
 * keys in list order. A request starts at the key that worked last time (the default at first).
 * When a key fails the next one is tried at once. After every other key has had its turn, the
 * default is tried again; if it works it becomes the key in use again.
 *
 * <b>Auto-rotate mode</b> (no default): each request starts at the key after the one that served
 * the previous request, so the load is spread over all keys.
 *
 * Pure Java and thread-safe; the caller reports results with {@link #onSuccess}/{@link #onAllFailed}.
 */
public final class KeyRotator {

    public static final class Key {
        public final long id;
        public final boolean enabled;
        public final boolean isDefault;

        public Key(long id, boolean enabled, boolean isDefault) {
            this.id = id;
            this.enabled = enabled;
            this.isDefault = isDefault;
        }
    }

    private long cursor = -1;

    /** Ids to try, in order. Empty when no key is enabled. */
    public synchronized List<Long> attemptOrder(List<Key> keys) {
        List<Long> enabled = new ArrayList<>();
        long def = -1;
        for (Key k : keys) {
            if (!k.enabled) {
                continue;
            }
            if (k.isDefault && def == -1) {
                def = k.id;
            } else {
                enabled.add(k.id);
            }
        }
        List<Long> order = new ArrayList<>();
        if (def != -1) {
            List<Long> seq = new ArrayList<>();
            seq.add(def);
            seq.addAll(enabled);
            int start = Math.max(0, seq.indexOf(cursor));
            for (int i = 0; i < seq.size(); i++) {
                order.add(seq.get((start + i) % seq.size()));
            }
            if (start == 0 && seq.size() > 1) {
                order.add(def); // one full cycle of the others done: retry the default
            }
            return order;
        }
        if (enabled.isEmpty()) {
            return order;
        }
        int idx = enabled.indexOf(cursor);
        int start = idx < 0 ? 0 : (idx + 1) % enabled.size();
        for (int i = 0; i < enabled.size(); i++) {
            order.add(enabled.get((start + i) % enabled.size()));
        }
        return order;
    }

    /** The key that answered; default mode keeps using it, rotate mode moves past it next time. */
    public synchronized void onSuccess(long id) {
        cursor = id;
    }

    /** Every key failed: in default mode the next request starts with the default again. */
    public synchronized void onAllFailed(List<Key> keys) {
        for (Key k : keys) {
            if (k.enabled && k.isDefault) {
                cursor = -1;
                return;
            }
        }
    }

    public synchronized long currentKey() {
        return cursor;
    }
}

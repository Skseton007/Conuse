/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Collects a user's messages while they are still typing.
 *
 * Every new message from the same chat pushes the reply deadline to "now + quiet time" (5 s), so
 * a burst of messages becomes one batch and gets one combined reply. {@code maxWaitMs} is a safety
 * cap so a non-stop sender still gets an answer. Pure Java: the engine supplies the clock.
 */
public final class MessageCombiner<T> {

    public static final long QUIET_MS = 5000;
    public static final long MAX_WAIT_MS = 60000;

    private static final class Batch<T> {
        final List<T> items = new ArrayList<>();
        long first;
        long deadline;
    }

    private final long quietMs;
    private final long maxWaitMs;
    private final Map<String, Batch<T>> batches = new LinkedHashMap<>();

    public MessageCombiner() {
        this(QUIET_MS, MAX_WAIT_MS);
    }

    public MessageCombiner(long quietMs, long maxWaitMs) {
        this.quietMs = quietMs;
        this.maxWaitMs = Math.max(quietMs, maxWaitMs);
    }

    /** Adds a message and returns the (possibly extended) time at which the batch is due. */
    public synchronized long add(String key, T item, long now) {
        Batch<T> batch = batches.get(key);
        if (batch == null) {
            batch = new Batch<>();
            batch.first = now;
            batches.put(key, batch);
        }
        batch.items.add(item);
        batch.deadline = Math.min(now + quietMs, batch.first + maxWaitMs);
        return batch.deadline;
    }

    /** Keys whose quiet time has passed, oldest first. */
    public synchronized List<String> dueKeys(long now) {
        List<String> due = new ArrayList<>();
        for (Map.Entry<String, Batch<T>> e : batches.entrySet()) {
            if (e.getValue().deadline <= now) {
                due.add(e.getKey());
            }
        }
        return due;
    }

    /** Removes the batch and returns its messages in arrival order (empty if none). */
    public synchronized List<T> take(String key) {
        Batch<T> batch = batches.remove(key);
        return batch == null ? new ArrayList<>() : batch.items;
    }

    public synchronized boolean has(String key) {
        return batches.containsKey(key);
    }

    public synchronized void cancel(String key) {
        batches.remove(key);
    }

    /** Cancels every batch whose key starts with the prefix (e.g. one account). */
    public synchronized void cancelPrefix(String prefix) {
        Iterator<String> it = batches.keySet().iterator();
        while (it.hasNext()) {
            if (it.next().startsWith(prefix)) {
                it.remove();
            }
        }
    }

    /** Earliest deadline of any batch, or {@link Long#MAX_VALUE} when nothing is waiting. */
    public synchronized long nextDeadline() {
        return nextDeadlineExcluding(null);
    }

    /** Earliest deadline of any batch not in {@code exclude}, or {@link Long#MAX_VALUE}. */
    public synchronized long nextDeadlineExcluding(java.util.Set<String> exclude) {
        long next = Long.MAX_VALUE;
        for (Map.Entry<String, Batch<T>> e : batches.entrySet()) {
            if (exclude != null && exclude.contains(e.getKey())) {
                continue;
            }
            next = Math.min(next, e.getValue().deadline);
        }
        return next;
    }

    public synchronized int size() {
        return batches.size();
    }
}

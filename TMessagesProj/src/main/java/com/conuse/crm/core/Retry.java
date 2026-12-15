/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

/**
 * Pure: how long to wait after a failed pre-send check. Two kinds of failure:
 * <ul>
 * <li>one person's check failed (Telegram answered an error for that chat): that person waits
 * 2, 5, 15, 45 minutes; after {@link #PERSON_TRIES} failures the reminder is marked failed;</li>
 * <li>no connection (no answer at all): everyone waits, 1, 2, 4 … up to 30 minutes, and nobody is
 * marked failed, because the phone was simply offline.</li>
 * </ul>
 * Never a fixed short retry.
 */
public final class Retry {

    private static final long MIN = 60_000L;
    private static final long[] PERSON_WAIT = {2 * MIN, 5 * MIN, 15 * MIN, 45 * MIN};
    /** Failed checks allowed per reminder; the next failure marks it failed. */
    public static final int PERSON_TRIES = PERSON_WAIT.length;
    private static final long NET_FIRST = MIN;
    private static final long NET_MAX = 30 * MIN;

    private Retry() {
    }

    /**
     * Wait after the person's {@code failures}-th failed check (1 = first failure), or -1 = give up.
     *
     * @param scale 1 normally; test builds pass a smaller number (fast test mode)
     */
    public static long personWait(int failures, double scale) {
        if (failures < 1 || failures > PERSON_WAIT.length) {
            return -1;
        }
        return Math.max(1000L, (long) (PERSON_WAIT[failures - 1] * scale));
    }

    /** Wait after the {@code failures}-th check in a row with no connection (1 = first). Never gives up. */
    public static long networkWait(int failures) {
        if (failures < 1) {
            return NET_FIRST;
        }
        long w = NET_FIRST << Math.min(failures - 1, 10);
        return Math.min(w, NET_MAX);
    }

    /** Seconds from Telegram's "FLOOD_WAIT_123" (also FLOOD_PREMIUM_WAIT_123), or -1. */
    public static int floodSeconds(String error) {
        if (error == null) {
            return -1;
        }
        int i = error.lastIndexOf('_');
        if (!error.startsWith("FLOOD_") || i < 0 || i == error.length() - 1) {
            return -1;
        }
        try {
            return Integer.parseInt(error.substring(i + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}

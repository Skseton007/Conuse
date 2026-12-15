/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.transfer;

import java.util.HashMap;
import java.util.List;

/**
 * Checks each downloaded part and the finished file, for one download.
 *
 * Every part travels inside MTProto, whose message key is a SHA-256 over the plaintext, so a part
 * that arrives is byte-for-byte what the server sent. What can still go wrong is size: a part can
 * come back short, or empty, before the end of the file. Upstream then leaves a hole or declares the
 * file finished early. This class spots those cases so that only the affected part is asked for
 * again. Missing ranges are also saved by upstream's parts file, so a cut connection or an app
 * restart resumes from the same point.
 *
 * Pure Java (no Android), so it is unit-tested directly.
 */
public final class PartVerifier {

    /** After this many tries of the same part, fall back to upstream behaviour instead of looping. */
    public static final int MAX_RETRIES_PER_PART = 3;
    /** Times the whole-file check may send the download back for missing ranges. */
    public static final int MAX_FINISH_RETRIES = 3;

    private final HashMap<Long, Integer> partRetries = new HashMap<>();
    private int finishRetries;

    /** Bytes the part at {@code offset} should hold, or -1 if the file size is unknown or offset is past the end. */
    public static long expectedPartSize(long totalBytes, long offset, int chunkSize) {
        if (totalBytes <= 0 || chunkSize <= 0 || offset < 0 || offset >= totalBytes) {
            return -1;
        }
        return Math.min(chunkSize, totalBytes - offset);
    }

    /** True when a part came back with fewer bytes than it should have (including zero). */
    public static boolean isIncomplete(long totalBytes, long offset, int chunkSize, int receivedBytes) {
        long expected = expectedPartSize(totalBytes, offset, chunkSize);
        return expected > 0 && receivedBytes < expected;
    }

    /** Whether to ask for the part at {@code offset} again; counts the try. */
    public synchronized boolean shouldRetryPart(long offset) {
        Integer tries = partRetries.get(offset);
        int n = tries == null ? 0 : tries;
        if (n >= MAX_RETRIES_PER_PART) {
            return false;
        }
        partRetries.put(offset, n + 1);
        return true;
    }

    /** Whether to send a finished-looking download back for its missing ranges; counts the try. */
    public synchronized boolean shouldRetryFinish() {
        if (finishRetries >= MAX_FINISH_RETRIES) {
            return false;
        }
        finishRetries++;
        return true;
    }

    /** Total bytes still missing, given [start, end) ranges. */
    public static long missingBytes(List<long[]> ranges) {
        long sum = 0;
        if (ranges != null) {
            for (long[] r : ranges) {
                if (r[1] > r[0]) {
                    sum += r[1] - r[0];
                }
            }
        }
        return sum;
    }

    /** Start of the chunk containing {@code offset} (Telegram only accepts chunk-aligned offsets). */
    public static long alignDown(long offset, int chunkSize) {
        return chunkSize <= 0 ? offset : (offset / chunkSize) * chunkSize;
    }

    /** End of the chunk containing {@code end - 1}, capped at the file size. */
    public static long alignUp(long end, int chunkSize, long totalBytes) {
        if (chunkSize <= 0) {
            return end;
        }
        long aligned = ((end + chunkSize - 1) / chunkSize) * chunkSize;
        return totalBytes > 0 ? Math.min(aligned, totalBytes) : aligned;
    }
}

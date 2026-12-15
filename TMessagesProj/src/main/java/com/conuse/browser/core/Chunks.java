/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

/** How a file of known size is split into ranges, and how much of each range is already on disk (pure). */
public final class Chunks {

    public static final long SIZE = 4L * 1024 * 1024;

    public final long total;
    public final long[] got;

    public Chunks(long total) {
        this.total = total;
        this.got = new long[count(total)];
    }

    public static int count(long total) {
        return total <= 0 ? 0 : (int) ((total + SIZE - 1) / SIZE);
    }

    public long start(int i) {
        return i * SIZE;
    }

    public long length(int i) {
        return Math.min(SIZE, total - start(i));
    }

    public boolean done(int i) {
        return got[i] >= length(i);
    }

    public long received() {
        long sum = 0;
        for (long g : got) {
            sum += g;
        }
        return sum;
    }

    public boolean complete() {
        for (int i = 0; i < got.length; i++) {
            if (got[i] != length(i)) {
                return false;
            }
        }
        return true;
    }

    /** "got0,got1,..." for saving; {@link #restore} ignores anything that no longer fits. */
    public String save() {
        StringBuilder sb = new StringBuilder();
        for (long g : got) {
            sb.append(g).append(',');
        }
        return sb.toString();
    }

    public void restore(String saved) {
        if (saved == null || saved.isEmpty()) {
            return;
        }
        String[] parts = saved.split(",");
        if (parts.length != got.length) {
            return;
        }
        for (int i = 0; i < parts.length; i++) {
            try {
                long v = Long.parseLong(parts[i]);
                got[i] = v >= 0 && v <= length(i) ? v : 0;
            } catch (NumberFormatException e) {
                got[i] = 0;
            }
        }
    }

    /** Total size from "bytes 0-0/12345"; -1 when the server did not say. */
    public static long totalFromContentRange(String header) {
        if (header == null) {
            return -1;
        }
        int slash = header.lastIndexOf('/');
        if (slash < 0) {
            return -1;
        }
        try {
            return Long.parseLong(header.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}

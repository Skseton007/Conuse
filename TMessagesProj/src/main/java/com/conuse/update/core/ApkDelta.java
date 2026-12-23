package com.conuse.update.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "Download only what changed": an APK is a zip, and most big files in it (the browser engine) stay the same
 * between two Conuse versions. The new APK is put together from the installed one plus the changed bytes; the
 * whole file is checked with SHA-256 afterwards. Pure, unit-tested.
 */
public final class ApkDelta {

    /** Smaller files are not worth an extra request. */
    public static final int MIN_REUSE = 256 * 1024;
    /** The end-of-zip record is in the last bytes of the file (22 bytes + a comment). */
    public static final int TAIL = 64 * 1024;

    public static final class Entry {
        public String name;
        public int method;
        public int flags;
        public long crc;
        public long packed;
        public long size;
        public long header; // place of its local header
    }

    /** A run of bytes of the new file: from the installed APK (local >= 0) or from the internet (local = -1). */
    public static final class Piece {
        public final long at;
        public final long length;
        public final long local;

        Piece(long at, long length, long local) {
            this.at = at;
            this.length = length;
            this.local = local;
        }
    }

    private ApkDelta() {
    }

    /** {place, length} of the central directory, or null. */
    public static long[] directory(byte[] tail, long fileSize) {
        for (int i = tail.length - 22; i >= 0; i--) {
            if (u32(tail, i) == 0x06054b50L) {
                long length = u32(tail, i + 12);
                long at = u32(tail, i + 16);
                if (at + length <= fileSize && at != 0xFFFFFFFFL) {
                    return new long[]{at, length};
                }
            }
        }
        return null;
    }

    public static List<Entry> entries(byte[] cd) {
        List<Entry> out = new ArrayList<>();
        int p = 0;
        while (p + 46 <= cd.length && u32(cd, p) == 0x02014b50L) {
            Entry e = new Entry();
            e.flags = u16(cd, p + 8);
            e.method = u16(cd, p + 10);
            e.crc = u32(cd, p + 16);
            e.packed = u32(cd, p + 20);
            e.size = u32(cd, p + 24);
            int name = u16(cd, p + 28);
            e.header = u32(cd, p + 42);
            if (p + 46 + name > cd.length) {
                break;
            }
            e.name = new String(cd, p + 46, name, StandardCharsets.UTF_8);
            out.add(e);
            p += 46 + name + u16(cd, p + 30) + u16(cd, p + 32);
        }
        return out;
    }

    /** Where an entry's bytes start, from the first 30 bytes of its local header. */
    public static long dataStart(Entry e, byte[] localHeader) {
        return u32(localHeader, 0) != 0x04034b50L ? -1 : e.header + 30 + u16(localHeader, 26) + u16(localHeader, 28);
    }

    /** Finds an installed file's bytes; -1 = not usable. */
    public interface LocalStart {
        long of(Entry e);
    }

    /** The new file, first byte to last. */
    public static List<Piece> plan(List<Entry> fresh, List<Entry> installed, long fileSize, LocalStart start) {
        Map<String, Entry> have = new HashMap<>();
        for (Entry e : installed) {
            have.put(e.name, e);
        }
        List<Entry> sorted = new ArrayList<>(fresh);
        Collections.sort(sorted, (a, b) -> Long.compare(a.header, b.header));
        List<Piece> out = new ArrayList<>();
        long at = 0;
        for (int i = 0; i + 1 < sorted.size(); i++) { // the last one is followed by the signature: fetched
            Entry e = sorted.get(i);
            Entry old = have.get(e.name);
            if (old == null || e.packed < MIN_REUSE || old.crc != e.crc || old.packed != e.packed || old.size != e.size
                    || old.method != e.method || (e.flags & 8) != 0) {
                continue;
            }
            long from = sorted.get(i + 1).header - e.packed; // its bytes end where the next file begins
            long local = from < e.header + 30 || from < at ? -1 : start.of(old);
            if (local < 0) {
                continue;
            }
            if (from > at) {
                out.add(new Piece(at, from - at, -1));
            }
            out.add(new Piece(from, e.packed, local));
            at = from + e.packed;
        }
        if (at < fileSize) {
            out.add(new Piece(at, fileSize - at, -1));
        }
        return out;
    }

    public static long toFetch(List<Piece> plan) {
        long n = 0;
        for (Piece p : plan) {
            n += p.local < 0 ? p.length : 0;
        }
        return n;
    }

    private static int u16(byte[] b, int i) {
        return (b[i] & 255) | (b[i + 1] & 255) << 8;
    }

    private static long u32(byte[] b, int i) {
        return u16(b, i) | (long) u16(b, i + 2) << 16;
    }
}

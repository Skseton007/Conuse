package com.conuse.update;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.conuse.update.core.ApkDelta;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ApkDeltaTest {

    private static byte[] bytes(int seed, int size) {
        byte[] b = new byte[size];
        new Random(seed).nextBytes(b);
        return b;
    }

    private static void add(ZipOutputStream z, String name, byte[] data, int padding) throws Exception {
        ZipEntry e = new ZipEntry(name);
        CRC32 crc = new CRC32();
        crc.update(data);
        e.setMethod(ZipEntry.STORED);
        e.setSize(data.length);
        e.setCompressedSize(data.length);
        e.setCrc(crc.getValue());
        if (padding > 0) {
            byte[] extra = new byte[4 + padding];
            extra[0] = 0x35;
            extra[1] = (byte) 0xd9;
            extra[2] = (byte) padding;
            e.setExtra(extra);
        }
        z.putNextEntry(e);
        z.write(data);
        z.closeEntry();
    }

    private static List<ApkDelta.Entry> read(byte[] zip) {
        byte[] tail = Arrays.copyOfRange(zip, Math.max(0, zip.length - ApkDelta.TAIL), zip.length);
        long[] cd = ApkDelta.directory(tail, zip.length);
        assertNotNull(cd);
        return ApkDelta.entries(Arrays.copyOfRange(zip, (int) cd[0], (int) (cd[0] + cd[1])));
    }

    @Test
    public void putsTheNewFileTogether() throws Exception {
        byte[] engine = bytes(1, 900_000);
        byte[] omni = bytes(2, 400_000);
        ByteArrayOutputStream a = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(a)) {
            add(z, "small.txt", bytes(3, 100), 0);
            add(z, "lib/libxul.so", engine, 40);
            add(z, "classes.dex", bytes(4, 500_000), 0);
            add(z, "omni.ja", omni, 0);
            add(z, "last.txt", bytes(5, 50), 0);
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            add(z, "new.txt", bytes(6, 3000), 0);
            add(z, "omni.ja", omni, 12);
            add(z, "classes.dex", bytes(7, 500_000), 0);
            add(z, "lib/libxul.so", engine, 0);
            add(z, "last.txt", bytes(8, 70), 0);
        }
        byte[] old = a.toByteArray();
        byte[] fresh = b.toByteArray();
        List<ApkDelta.Piece> plan = ApkDelta.plan(read(fresh), read(old), fresh.length,
                e -> ApkDelta.dataStart(e, Arrays.copyOfRange(old, (int) e.header, (int) e.header + 30)));
        byte[] built = new byte[fresh.length];
        long at = 0;
        for (ApkDelta.Piece p : plan) {
            assertEquals(at, p.at);
            System.arraycopy(p.local < 0 ? fresh : old, (int) (p.local < 0 ? p.at : p.local), built, (int) p.at, (int) p.length);
            at += p.length;
        }
        assertEquals(fresh.length, at);
        assertArrayEquals(fresh, built);
        assertTrue(ApkDelta.toFetch(plan) < 510_000);
    }

    @Test
    public void nothingInCommonFetchesEverything() throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            add(z, "a", bytes(6, 300_000), 0);
            add(z, "b", bytes(7, 10), 0);
        }
        byte[] fresh = b.toByteArray();
        List<ApkDelta.Piece> plan = ApkDelta.plan(read(fresh), new java.util.ArrayList<>(), fresh.length, e -> 0);
        assertEquals(1, plan.size());
        assertEquals(fresh.length, ApkDelta.toFetch(plan));
    }
}

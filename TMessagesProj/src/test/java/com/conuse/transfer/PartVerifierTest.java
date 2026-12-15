package com.conuse.transfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class PartVerifierTest {

    private static final int CHUNK = 512 * 1024;

    @Test
    public void expectedSizeIsChunkInsideFileAndRemainderAtEnd() {
        long total = 3L * CHUNK + 1000;
        assertEquals(CHUNK, PartVerifier.expectedPartSize(total, 0, CHUNK));
        assertEquals(CHUNK, PartVerifier.expectedPartSize(total, 2L * CHUNK, CHUNK));
        assertEquals(1000, PartVerifier.expectedPartSize(total, 3L * CHUNK, CHUNK));
    }

    @Test
    public void expectedSizeUnknownWhenTotalUnknownOrPastEnd() {
        assertEquals(-1, PartVerifier.expectedPartSize(0, 0, CHUNK));
        assertEquals(-1, PartVerifier.expectedPartSize(-1, 0, CHUNK));
        assertEquals(-1, PartVerifier.expectedPartSize(CHUNK, CHUNK, CHUNK));
    }

    @Test
    public void shortAndEmptyPartsAreIncomplete() {
        long total = 4L * CHUNK;
        assertTrue(PartVerifier.isIncomplete(total, CHUNK, CHUNK, CHUNK - 1));
        assertTrue(PartVerifier.isIncomplete(total, CHUNK, CHUNK, 0));
        assertFalse(PartVerifier.isIncomplete(total, CHUNK, CHUNK, CHUNK));
    }

    @Test
    public void lastPartWithExactRemainderIsComplete() {
        long total = 2L * CHUNK + 777;
        assertFalse(PartVerifier.isIncomplete(total, 2L * CHUNK, CHUNK, 777));
        assertTrue(PartVerifier.isIncomplete(total, 2L * CHUNK, CHUNK, 776));
    }

    @Test
    public void unknownSizeIsNeverFlagged() {
        assertFalse(PartVerifier.isIncomplete(0, 0, CHUNK, 10));
    }

    @Test
    public void retriesAreLimitedPerPart() {
        PartVerifier v = new PartVerifier();
        for (int i = 0; i < PartVerifier.MAX_RETRIES_PER_PART; i++) {
            assertTrue(v.shouldRetryPart(CHUNK));
        }
        assertFalse(v.shouldRetryPart(CHUNK));
        // Another part has its own budget.
        assertTrue(v.shouldRetryPart(2L * CHUNK));
    }

    @Test
    public void finishRetriesAreLimited() {
        PartVerifier v = new PartVerifier();
        for (int i = 0; i < PartVerifier.MAX_FINISH_RETRIES; i++) {
            assertTrue(v.shouldRetryFinish());
        }
        assertFalse(v.shouldRetryFinish());
    }

    @Test
    public void alignmentKeepsRequestsOnChunkBoundaries() {
        long total = 5L * CHUNK + 10;
        assertEquals(CHUNK, PartVerifier.alignDown(CHUNK + 100, CHUNK));
        assertEquals(2L * CHUNK, PartVerifier.alignUp(CHUNK + 100, CHUNK, total));
        assertEquals(total, PartVerifier.alignUp(total - 1, CHUNK, total));
        assertEquals(0, PartVerifier.alignDown(0, CHUNK));
    }

    @Test
    public void missingBytesSumsRanges() {
        assertEquals(30, PartVerifier.missingBytes(Arrays.asList(new long[]{0, 10}, new long[]{50, 70})));
        assertEquals(0, PartVerifier.missingBytes(null));
    }

    @Test
    public void connectionIndexSpreadsEvenlyForAnyCount() {
        for (int connections = TransferSettings.MIN; connections <= TransferSettings.MAX; connections++) {
            Set<Integer> used = new HashSet<>();
            for (int request = 0; request < connections * 3; request++) {
                int index = TransferSettings.connectionIndex(request, connections);
                assertTrue(index >= 0 && index < connections);
                used.add(index);
            }
            assertEquals("all connections used for " + connections, connections, used.size());
        }
        assertEquals(5, TransferSettings.connectionIndex(-1, 6));
    }

    @Test
    public void clampKeepsSettingInRange() {
        assertEquals(TransferSettings.MIN, TransferSettings.clamp(0));
        assertEquals(TransferSettings.MAX, TransferSettings.clamp(99));
        assertEquals(6, TransferSettings.clamp(6));
    }
}

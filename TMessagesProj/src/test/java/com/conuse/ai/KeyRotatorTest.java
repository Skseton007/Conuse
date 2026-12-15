package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.core.KeyRotator;
import com.conuse.ai.core.KeyRotator.Key;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class KeyRotatorTest {

    private static Key k(long id) {
        return new Key(id, true, false);
    }

    private static Key def(long id) {
        return new Key(id, true, true);
    }

    private static List<Long> ids(long... v) {
        Long[] out = new Long[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = v[i];
        }
        return Arrays.asList(out);
    }

    @Test
    public void defaultIsTriedFirstWhereverItSitsThenOthersThenDefaultAgain() {
        KeyRotator r = new KeyRotator();
        List<Key> keys = Arrays.asList(k(1), def(2), k(3));
        assertEquals(ids(2, 1, 3, 2), r.attemptOrder(keys));
    }

    @Test
    public void workingFallbackKeyIsKeptAndDefaultRetriedAfterTheCycle() {
        KeyRotator r = new KeyRotator();
        List<Key> keys = Arrays.asList(def(1), k(2), k(3), k(4));
        // default failed, key 3 answered
        r.onSuccess(3);
        // next request: keep 3, then 4, then (cycle done) the default, then 2
        assertEquals(ids(3, 4, 1, 2), r.attemptOrder(keys));
        // the default worked again: back to the default first
        r.onSuccess(1);
        assertEquals(ids(1, 2, 3, 4, 1), r.attemptOrder(keys));
    }

    @Test
    public void allFailedInDefaultModeStartsWithDefaultNextTime() {
        KeyRotator r = new KeyRotator();
        List<Key> keys = Arrays.asList(def(1), k(2));
        r.onSuccess(2);
        r.onAllFailed(keys);
        assertEquals(ids(1, 2, 1), r.attemptOrder(keys));
    }

    @Test
    public void withoutDefaultKeysTakeTurns() {
        KeyRotator r = new KeyRotator();
        List<Key> keys = Arrays.asList(k(1), k(2), k(3));
        assertEquals(ids(1, 2, 3), r.attemptOrder(keys));
        r.onSuccess(1);
        assertEquals(ids(2, 3, 1), r.attemptOrder(keys));
        r.onSuccess(2);
        assertEquals(ids(3, 1, 2), r.attemptOrder(keys));
        r.onSuccess(3);
        assertEquals(ids(1, 2, 3), r.attemptOrder(keys));
    }

    @Test
    public void rotationSkipsAFailedKeyAndContinuesAfterTheOneThatWorked() {
        KeyRotator r = new KeyRotator();
        List<Key> keys = Arrays.asList(k(1), k(2), k(3));
        r.attemptOrder(keys);  // 1 failed, 2 answered
        r.onSuccess(2);
        assertEquals(ids(3, 1, 2), r.attemptOrder(keys));
    }

    @Test
    public void disabledKeysAreNeverTried() {
        KeyRotator r = new KeyRotator();
        List<Key> keys = Arrays.asList(new Key(1, false, false), k(2), new Key(3, false, true), k(4));
        // disabled default = no default = auto-rotate
        assertEquals(ids(2, 4), r.attemptOrder(keys));
    }

    @Test
    public void singleDefaultKeyIsTriedOnce() {
        assertEquals(ids(9), new KeyRotator().attemptOrder(Arrays.asList(def(9))));
    }

    @Test
    public void noKeysMeansNothingToTry() {
        assertTrue(new KeyRotator().attemptOrder(Arrays.asList(new Key(1, false, false))).isEmpty());
    }

    @Test
    public void deletedCursorKeyFallsBackToStart() {
        KeyRotator r = new KeyRotator();
        r.onSuccess(77);
        assertEquals(ids(1, 2, 1), r.attemptOrder(Arrays.asList(def(1), k(2))));
        assertEquals(ids(1, 2), new KeyRotator().attemptOrder(Arrays.asList(k(1), k(2))));
    }
}

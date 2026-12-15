/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Saved website logins. Passwords are encrypted with an AES-256-GCM key that lives in the Android
 * Keystore (alias {@code conuse_browser_logins}) and never leaves it; the database holds only
 * IV + ciphertext. Logins are never written to any backup file.
 */
public final class Passwords {

    private static final String ALIAS = "conuse_browser_logins";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    public static final class Login {
        public String guid;
        public String origin;
        public String actionOrigin;
        public String realm;
        public String username;
        public String password;
        public long time;
    }

    private Passwords() {
    }

    private static synchronized SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static byte[] encrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance(TRANSFORMATION);
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV();
        byte[] body = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[1 + iv.length + body.length];
        out[0] = (byte) iv.length;
        System.arraycopy(iv, 0, out, 1, iv.length);
        System.arraycopy(body, 0, out, 1 + iv.length, body.length);
        return out;
    }

    private static String decrypt(byte[] blob) {
        try {
            int ivLen = blob[0];
            Cipher c = Cipher.getInstance(TRANSFORMATION);
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, blob, 1, ivLen));
            return new String(c.doFinal(blob, 1 + ivLen, blob.length - 1 - ivLen), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** Logins for an origin (e.g. "https://example.com"), or all of the profile's logins when origin is null. */
    public static List<Login> list(String profile, String origin) {
        List<Login> out = new ArrayList<>();
        String sql = "SELECT guid, origin, action_origin, realm, username, password, time FROM logins WHERE profile=?"
                + (origin == null ? "" : " AND origin=?") + " ORDER BY origin, username";
        String[] args = origin == null ? new String[]{profile} : new String[]{profile, origin};
        try (Cursor c = BrowserDb.get().getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                Login l = new Login();
                l.guid = c.getString(0);
                l.origin = c.getString(1);
                l.actionOrigin = c.getString(2);
                l.realm = c.getString(3);
                l.username = c.getString(4);
                l.password = decrypt(c.getBlob(5));
                l.time = c.getLong(6);
                if (l.password != null) {
                    out.add(l);
                }
            }
        }
        return out;
    }

    /** Saves a new login or updates the one with the same guid (or same origin + username). */
    public static void save(String profile, Login l) {
        try {
            if (l.guid == null || l.guid.isEmpty()) {
                try (Cursor c = BrowserDb.get().getReadableDatabase().rawQuery(
                        "SELECT guid FROM logins WHERE profile=? AND origin=? AND username=?",
                        new String[]{profile, l.origin, l.username == null ? "" : l.username})) {
                    l.guid = c.moveToFirst() ? c.getString(0) : UUID.randomUUID().toString();
                }
            }
            ContentValues v = new ContentValues();
            v.put("guid", l.guid);
            v.put("profile", profile);
            v.put("origin", l.origin);
            v.put("action_origin", l.actionOrigin);
            v.put("realm", l.realm);
            v.put("username", l.username == null ? "" : l.username);
            v.put("password", encrypt(l.password == null ? "" : l.password));
            v.put("time", System.currentTimeMillis());
            BrowserDb.get().getWritableDatabase().insertWithOnConflict("logins", null, v, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignore) {
            // Keystore unavailable: the login is simply not saved
        }
    }

    public static void markUsed(String guid) {
        ContentValues v = new ContentValues();
        v.put("used", System.currentTimeMillis());
        BrowserDb.get().getWritableDatabase().update("logins", v, "guid=?", new String[]{guid});
    }

    public static void delete(String guid) {
        BrowserDb.get().getWritableDatabase().delete("logins", "guid=?", new String[]{guid});
    }

    public static void clear(String profile) {
        BrowserDb.get().getWritableDatabase().delete("logins", "profile=?", new String[]{profile});
    }

    public static int count(String profile) {
        try (Cursor c = BrowserDb.get().getReadableDatabase().rawQuery("SELECT COUNT(*) FROM logins WHERE profile=?", new String[]{profile})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }
}

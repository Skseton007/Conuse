/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.telegram.messenger.ApplicationLoader;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Stores AI provider keys encrypted with an AES-256-GCM key that lives in the Android Keystore and
 * never leaves it. Only ciphertext is written to disk (prefs file {@value #PREFS}). The app's
 * backup agent backs up only Telegram's "saved_tokens" prefs, so this file is never in a backup;
 * Conuse's own backup file (Phase 5) must also skip it. Never log the plain value.
 */
public final class KeyVault {

    static final String PREFS = "conuse_ai_secrets";
    private static final String ALIAS = "conuse_ai_provider_keys";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private static final ConcurrentHashMap<Long, String> cache = new ConcurrentHashMap<>();

    private KeyVault() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static synchronized SecretKey secretKey() throws Exception {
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

    public static boolean put(long keyId, String secret) {
        if (secret == null || secret.trim().isEmpty()) {
            return false;
        }
        String value = secret.trim();
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] ct = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            String stored = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
            prefs().edit().putString("k" + keyId, stored).apply();
            cache.put(keyId, value);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** The plain key, or null if none is saved or it cannot be decrypted. */
    public static String get(long keyId) {
        String cached = cache.get(keyId);
        if (cached != null) {
            return cached;
        }
        String stored = prefs().getString("k" + keyId, null);
        if (stored == null) {
            return null;
        }
        try {
            int sep = stored.indexOf(':');
            byte[] iv = Base64.decode(stored.substring(0, sep), Base64.NO_WRAP);
            byte[] ct = Base64.decode(stored.substring(sep + 1), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
            String value = new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
            cache.put(keyId, value);
            return value;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean has(long keyId) {
        return cache.containsKey(keyId) || prefs().contains("k" + keyId);
    }

    public static void remove(long keyId) {
        cache.remove(keyId);
        prefs().edit().remove("k" + keyId).apply();
    }

    /** Masks the secret (and anything that looks like an API key) in text shown to the user. */
    public static String scrub(String text, String secret) {
        if (text == null) {
            return "";
        }
        String out = text;
        if (secret != null && secret.length() >= 6) {
            out = out.replace(secret, "***");
        }
        out = out.replaceAll("(sk|gsk|xai|sk-ant|sk-or|AIza|fm)[-_A-Za-z0-9]{8,}", "***");
        out = out.replaceAll("\\b[A-Za-z0-9_\\-]{32,}\\b", "***");
        return out;
    }
}

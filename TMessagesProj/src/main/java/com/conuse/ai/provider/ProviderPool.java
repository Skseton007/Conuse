/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

import com.conuse.ai.core.KeyRotator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs a request over the user's keys with instant failover (order from {@link KeyRotator}): the
 * next key is tried the moment one fails, with no waiting in between. Updates every key's status
 * and usage. Network work runs on {@link #EXECUTOR}; call the blocking methods only from there.
 */
public final class ProviderPool {

    /** Shared background threads for all AI calls (no new client or thread per message). */
    public static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "conuse-ai");
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });

    public static final class Outcome {
        public boolean ok;
        public ProviderClient.Result result;
        public AiKey key;
        /** "label: error" for every key that failed, in order. */
        public final List<String> errors = new ArrayList<>();

        public String lastError() {
            return errors.isEmpty() ? "No enabled AI key" : errors.get(errors.size() - 1);
        }
    }

    private static final KeyRotator rotator = new KeyRotator();

    private ProviderPool() {
    }

    private static List<KeyRotator.Key> rotatorKeys(List<AiKey> keys) {
        List<KeyRotator.Key> out = new ArrayList<>();
        for (AiKey k : keys) {
            out.add(new KeyRotator.Key(k.id, k.enabled, k.isDefault));
        }
        return out;
    }

    /**
     * Blocking. Tries keys in failover order until one answers.
     *
     * @param countAsReply true for a real auto-reply (counts in "replies"); tokens are always counted
     */
    public static Outcome complete(ProviderClient.Request req, boolean countAsReply) {
        Outcome out = new Outcome();
        List<AiKey> keys = AiKeys.list();
        List<KeyRotator.Key> rk = rotatorKeys(keys);
        for (long id : rotator.attemptOrder(rk)) {
            AiKey key = null;
            for (AiKey k : keys) {
                if (k.id == id) {
                    key = k;
                }
            }
            if (key == null) {
                continue;
            }
            try {
                ProviderClient.Result r = call(key, req);
                AiKeys.setState(id, AiKey.State.WORKING, "", r.latencyMs);
                AiKeys.recordUsage(id, countAsReply ? 1 : 0, r.inputTokens, r.outputTokens);
                rotator.onSuccess(id);
                out.ok = true;
                out.result = r;
                out.key = key;
                return out;
            } catch (ProviderClient.ProviderException e) {
                AiKeys.setState(id, e.state, e.getMessage(), 0);
                out.errors.add(key.displayName() + ": " + e.getMessage());
            } catch (RuntimeException e) { // an answer nobody expected: this key failed, the chat must not hang
                org.telegram.messenger.FileLog.e(e);
                AiKeys.setState(id, AiKey.State.ERROR, "Unexpected answer", 0);
                out.errors.add(key.displayName() + ": unexpected answer");
            }
        }
        rotator.onAllFailed(rk);
        return out;
    }

    /**
     * One call on one key. A key without a model gets one picked from the provider's list first;
     * if the provider says the model is unknown or retired, another model is picked from the list
     * and the call is retried once on the same key.
     */
    private static ProviderClient.Result call(AiKey key, ProviderClient.Request req) throws ProviderClient.ProviderException {
        String secret = KeyVault.get(key.id);
        if (key.model == null || key.model.trim().isEmpty()) {
            String m;
            try {
                m = pickModel(key, secret, null);
            } catch (ProviderClient.ProviderException e) {
                if (e.state == AiKey.State.INVALID_KEY || e.state == AiKey.State.RATE_LIMITED) {
                    throw e;
                }
                m = ModelPicker.fallback(key.type);
            }
            key.model = m;
            AiKeys.setModel(key.id, m, true);
        }
        try {
            return ProviderClient.complete(key, secret, req);
        } catch (ProviderClient.ProviderException e) {
            if (!ModelPicker.isModelError(e.getMessage())) {
                throw e;
            }
            String m;
            try {
                m = pickModel(key, secret, key.model);
            } catch (ProviderClient.ProviderException listFailed) {
                throw e;
            }
            if (m.equals(key.model)) {
                throw e;
            }
            key.model = m;
            AiKeys.setModel(key.id, m, true);
            return ProviderClient.complete(key, secret, req);
        }
    }

    /** Blocking. Best chat model this key can use (from the provider's own list), skipping {@code exclude}. */
    public static String pickModel(AiKey key, String secret, String exclude) throws ProviderClient.ProviderException {
        List<String> ids = new ArrayList<>(ProviderClient.listModels(key, secret));
        if (exclude != null) {
            ids.remove(exclude);
        }
        String m = ModelPicker.pick(key.type, ids);
        if (m == null) {
            throw new ProviderClient.ProviderException(AiKey.State.ERROR, "No chat model found for this key");
        }
        return m;
    }

    /** Blocking. Sends a tiny fake question to one key; no Telegram user is involved. */
    public static Outcome test(long keyId) {
        Outcome out = new Outcome();
        AiKey key = AiKeys.get(keyId);
        if (key == null) {
            out.errors.add("Key not found");
            return out;
        }
        ProviderClient.Request req = new ProviderClient.Request();
        req.system = "You are a connection test. Reply with the single word OK.";
        req.messages.add(new ProviderClient.Message(true, "Test: reply with OK."));
        req.maxTokens = 512; // thinking models need room before the word OK
        try {
            ProviderClient.Result r = call(key, req);
            AiKeys.setState(keyId, AiKey.State.WORKING, "", r.latencyMs);
            AiKeys.recordUsage(keyId, 0, r.inputTokens, r.outputTokens);
            out.ok = true;
            out.result = r;
            out.key = key;
        } catch (ProviderClient.ProviderException e) {
            AiKeys.setState(keyId, e.state, e.getMessage(), 0);
            out.errors.add(e.getMessage());
        }
        return out;
    }
}

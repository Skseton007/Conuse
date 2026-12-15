/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The list of AI keys (settings, order, default, status) and their usage. No secrets here: the
 * secret of each key is in {@link KeyVault}. All methods are thread-safe.
 */
public final class AiKeys {

    private static final String PREFS = "conuse_ai_keys";

    private static final List<AiKey> keys = new ArrayList<>();
    private static final Map<Long, UsageBook> usage = new HashMap<>();
    private static boolean loaded;
    private static long version;

    private AiKeys() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            JSONArray arr = new JSONArray(prefs().getString("list", "[]"));
            boolean migrated = false;
            for (int i = 0; i < arr.length(); i++) {
                AiKey k = AiKey.fromJson(arr.getJSONObject(i));
                migrated |= promoteCustom(k);
                keys.add(k);
            }
            if (migrated) {
                saveKeys();
            }
            JSONObject u = new JSONObject(prefs().getString("usage", "{}"));
            Iterator<String> it = u.keys();
            while (it.hasNext()) {
                String id = it.next();
                JSONObject o = u.getJSONObject(id);
                UsageBook book = new UsageBook();
                JSONArray t = o.optJSONArray("t");
                if (t != null && t.length() == 3) {
                    book.total.replies = t.getLong(0);
                    book.total.input = t.getLong(1);
                    book.total.output = t.getLong(2);
                }
                JSONObject d = o.optJSONObject("d");
                if (d != null) {
                    Iterator<String> days = d.keys();
                    while (days.hasNext()) {
                        String day = days.next();
                        JSONArray c = d.getJSONArray(day);
                        UsageBook.Counts counts = new UsageBook.Counts();
                        counts.replies = c.getLong(0);
                        counts.input = c.getLong(1);
                        counts.output = c.getLong(2);
                        book.days.put(Integer.parseInt(day), counts);
                    }
                }
                usage.put(Long.parseLong(id), book);
            }
        } catch (Exception ignore) {
        }
    }

    /** A Custom key whose URL belongs to a named provider (e.g. Groq) becomes that provider. */
    static boolean promoteCustom(AiKey k) {
        if (k.type != ProviderType.CUSTOM) {
            return false;
        }
        ProviderType named = ProviderType.fromBaseUrl(k.baseUrl);
        if (named == null) {
            return false;
        }
        k.type = named;
        k.baseUrl = "";
        return true;
    }

    private static void saveKeys() {
        version++;
        try {
            JSONArray arr = new JSONArray();
            for (AiKey k : keys) {
                arr.put(k.toJson());
            }
            prefs().edit().putString("list", arr.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    private static void saveUsage() {
        try {
            JSONObject u = new JSONObject();
            for (Map.Entry<Long, UsageBook> e : usage.entrySet()) {
                JSONObject o = new JSONObject();
                UsageBook b = e.getValue();
                o.put("t", new JSONArray().put(b.total.replies).put(b.total.input).put(b.total.output));
                JSONObject d = new JSONObject();
                for (Map.Entry<Integer, UsageBook.Counts> day : b.days.entrySet()) {
                    UsageBook.Counts c = day.getValue();
                    d.put(String.valueOf(day.getKey()), new JSONArray().put(c.replies).put(c.input).put(c.output));
                }
                o.put("d", d);
                u.put(String.valueOf(e.getKey()), o);
            }
            prefs().edit().putString("usage", u.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    /** Copies of all keys in list order. */
    public static synchronized List<AiKey> list() {
        ensureLoaded();
        List<AiKey> out = new ArrayList<>();
        for (AiKey k : keys) {
            out.add(k.copy());
        }
        return out;
    }

    public static synchronized AiKey get(long id) {
        ensureLoaded();
        for (AiKey k : keys) {
            if (k.id == id) {
                return k.copy();
            }
        }
        return null;
    }

    public static synchronized boolean hasUsableKey() {
        ensureLoaded();
        for (AiKey k : keys) {
            if (k.enabled) {
                return true;
            }
        }
        return false;
    }

    public static synchronized long version() {
        return version;
    }

    /** Adds or updates a key. A null/empty secret keeps the saved one. */
    public static synchronized boolean save(AiKey key, String secret) {
        ensureLoaded();
        promoteCustom(key);
        if (key.id == 0) {
            key.id = System.currentTimeMillis();
            for (AiKey k : keys) {
                if (k.id >= key.id) {
                    key.id = k.id + 1;
                }
            }
            if (secret == null || !KeyVault.put(key.id, secret)) {
                return false;
            }
            keys.add(key.copy());
        } else {
            if (secret != null && !secret.trim().isEmpty() && !KeyVault.put(key.id, secret)) {
                return false;
            }
            for (int i = 0; i < keys.size(); i++) {
                if (keys.get(i).id == key.id) {
                    AiKey old = keys.get(i);
                    AiKey copy = key.copy();
                    boolean changed = secret != null && !secret.trim().isEmpty()
                            || old.type != copy.type || !old.model.equals(copy.model) || !old.effectiveBaseUrl().equals(copy.effectiveBaseUrl());
                    if (changed) {
                        copy.state = AiKey.State.UNTESTED;
                        copy.stateText = "";
                    } else {
                        copy.state = old.state;
                        copy.stateText = old.stateText;
                        copy.lastLatencyMs = old.lastLatencyMs;
                        copy.stateTime = old.stateTime;
                    }
                    copy.isDefault = old.isDefault;
                    keys.set(i, copy);
                }
            }
        }
        saveKeys();
        return true;
    }

    public static synchronized void delete(long id) {
        ensureLoaded();
        for (Iterator<AiKey> it = keys.iterator(); it.hasNext(); ) {
            if (it.next().id == id) {
                it.remove();
            }
        }
        usage.remove(id);
        KeyVault.remove(id);
        saveKeys();
        saveUsage();
    }

    /** Makes this key the default, or clears the default if it already is (auto-rotate mode). */
    public static synchronized void toggleDefault(long id) {
        ensureLoaded();
        for (AiKey k : keys) {
            if (k.id == id) {
                k.isDefault = !k.isDefault;
            } else {
                k.isDefault = false;
            }
        }
        saveKeys();
    }

    public static synchronized void setEnabled(long id, boolean enabled) {
        ensureLoaded();
        for (AiKey k : keys) {
            if (k.id == id) {
                k.enabled = enabled;
            }
        }
        saveKeys();
    }

    public static synchronized void move(long id, int delta) {
        ensureLoaded();
        for (int i = 0; i < keys.size(); i++) {
            if (keys.get(i).id == id) {
                int j = i + delta;
                if (j >= 0 && j < keys.size()) {
                    AiKey k = keys.remove(i);
                    keys.add(j, k);
                    saveKeys();
                }
                return;
            }
        }
    }

    public static synchronized void setModel(long id, String model, boolean auto) {
        ensureLoaded();
        for (AiKey k : keys) {
            if (k.id == id) {
                k.model = model;
                k.autoModel = auto;
            }
        }
        saveKeys();
    }

    public static synchronized void setState(long id, AiKey.State state, String text, long latencyMs) {
        ensureLoaded();
        for (AiKey k : keys) {
            if (k.id == id) {
                k.state = state;
                k.stateText = text == null ? "" : text;
                k.lastLatencyMs = latencyMs;
                k.stateTime = System.currentTimeMillis();
            }
        }
        saveKeys();
    }

    public static synchronized void recordUsage(long id, long replies, long input, long output) {
        ensureLoaded();
        UsageBook book = usage.get(id);
        if (book == null) {
            book = new UsageBook();
            usage.put(id, book);
        }
        book.record(System.currentTimeMillis(), replies, input, output);
        saveUsage();
    }

    public static synchronized UsageBook.Summary usage(long id) {
        ensureLoaded();
        UsageBook book = usage.get(id);
        return book == null ? new UsageBook.Summary() : book.summary(System.currentTimeMillis());
    }

    /** Combined usage of every key that still exists. */
    public static synchronized UsageBook.Summary totalUsage() {
        ensureLoaded();
        UsageBook.Summary all = new UsageBook.Summary();
        long now = System.currentTimeMillis();
        for (AiKey k : keys) {
            UsageBook book = usage.get(k.id);
            if (book != null) {
                all.add(book.summary(now));
            }
        }
        return all;
    }
}

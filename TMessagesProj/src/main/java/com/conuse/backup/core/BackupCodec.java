/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.backup.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The backup file: which settings files go in (never login sessions or API keys), and how a
 * settings map is written to JSON and read back with its value types. Pure Java, unit-tested.
 */
public final class BackupCodec {

    public static final String FORMAT = "conuse-backup";
    public static final int VERSION = 1;

    /** Settings files that are backed up whole. */
    public static final List<String> INCLUDED = Arrays.asList(
            "conuse_ai",          // AI settings, instructions, examples, block list, per-chat switches, channels, payment
            "conuse_transfer",    // parallel connections
            "conuse_templates",   // quick replies (their files are added separately)
            "conuse_schedules",   // scheduled messages and posts
            "conuse_look",        // Conuse theme choices
            "conuse_browser",     // browser settings, bookmarks, search engine
            "conuse_youtube",     // YouTube section switches
            "conuse_browser_profiles", // browser profiles (their bookmarks etc. are in "browser")
            "conuse_account_order",    // account order + default account (by user id)
            "conuse_crm",              // CRM settings (the CRM data itself is the backup's "crm" part)
            "conuse_pins"              // chats pinned on this phone past Telegram's limit (by user id)
    );

    /**
     * Never in a backup: encrypted AI keys, the key list (only provider names are exported),
     * chat memory and other per-phone state. Login sessions live in Telegram's own files and are
     * never read by the backup at all.
     */
    public static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            "conuse_ai_secrets", "conuse_ai_keys", "conuse_ai_memory", "conuse_ai_newusers", "conuse_ai_flags",
            "conuse_channel_jobs", "userconfing", "userconfig", "mainconfig", "saved_tokens", "saved_tokens_login"));

    /** Keys inside included files that are dropped anyway (state, not settings). */
    private static final Set<String> DROP_KEY_PREFIXES = new HashSet<>(Arrays.asList("secret", "token", "apikey", "api_key", "password", "passcode",
            "consent_pending")); // customers' messages waiting for their AI-consent answer: chat text, never in a backup

    private BackupCodec() {
    }

    public static boolean isIncluded(String prefsName) {
        return prefsName != null && INCLUDED.contains(prefsName) && !NEVER.contains(prefsName);
    }

    static boolean dropKey(String key) {
        String k = key.toLowerCase(java.util.Locale.ROOT);
        for (String p : DROP_KEY_PREFIXES) {
            if (k.contains(p)) {
                return true;
            }
        }
        return false;
    }

    /** {"key": {"t": "s|b|i|l|f|set", "v": value}} */
    public static JSONObject encodePrefs(Map<String, ?> all) throws JSONException {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (e.getKey() == null || dropKey(e.getKey())) {
                continue;
            }
            Object v = e.getValue();
            JSONObject item = new JSONObject();
            if (v instanceof String) {
                item.put("t", "s").put("v", v);
            } else if (v instanceof Boolean) {
                item.put("t", "b").put("v", v);
            } else if (v instanceof Integer) {
                item.put("t", "i").put("v", v);
            } else if (v instanceof Long) {
                item.put("t", "l").put("v", v);
            } else if (v instanceof Float) {
                item.put("t", "f").put("v", (double) (Float) v);
            } else if (v instanceof Set) {
                JSONArray a = new JSONArray();
                for (Object o : (Set<?>) v) {
                    a.put(String.valueOf(o));
                }
                item.put("t", "set").put("v", a);
            } else {
                continue;
            }
            out.put(e.getKey(), item);
        }
        return out;
    }

    /** Back to typed values (String, Boolean, Integer, Long, Float, Set&lt;String&gt;). */
    public static Map<String, Object> decodePrefs(JSONObject in) {
        Map<String, Object> out = new HashMap<>();
        if (in == null) {
            return out;
        }
        Iterator<String> it = in.keys();
        while (it.hasNext()) {
            String key = it.next();
            JSONObject item = in.optJSONObject(key);
            if (item == null || dropKey(key)) {
                continue;
            }
            switch (item.optString("t")) {
                case "s":
                    out.put(key, item.optString("v"));
                    break;
                case "b":
                    out.put(key, item.optBoolean("v"));
                    break;
                case "i":
                    out.put(key, item.optInt("v"));
                    break;
                case "l":
                    out.put(key, item.optLong("v"));
                    break;
                case "f":
                    out.put(key, (float) item.optDouble("v"));
                    break;
                case "set": {
                    JSONArray a = item.optJSONArray("v");
                    Set<String> s = new HashSet<>();
                    if (a != null) {
                        for (int i = 0; i < a.length(); i++) {
                            s.add(a.optString(i));
                        }
                    }
                    out.put(key, s);
                    break;
                }
                default:
                    break;
            }
        }
        return out;
    }

    /** Provider list with names only: from the AI key list JSON keep type and label, nothing else. */
    public static JSONArray providerNames(String keyListJson) {
        JSONArray out = new JSONArray();
        try {
            JSONArray arr = new JSONArray(keyListJson == null ? "[]" : keyListJson);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject k = arr.optJSONObject(i);
                if (k == null) {
                    continue;
                }
                JSONObject p = new JSONObject();
                p.put("type", k.optString("type", "CUSTOM"));
                p.put("label", k.optString("label", ""));
                out.put(p);
            }
        } catch (JSONException ignore) {
        }
        return out;
    }

    /** Throws if this is not a Conuse backup this version can read. */
    public static void check(JSONObject root) throws JSONException {
        if (!FORMAT.equals(root.optString("format"))) {
            throw new JSONException("Not a Conuse backup file");
        }
        if (root.optInt("version") > VERSION) {
            throw new JSONException("This backup was made by a newer Conuse. Update the app first.");
        }
    }
}

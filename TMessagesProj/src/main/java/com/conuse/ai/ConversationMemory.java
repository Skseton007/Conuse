/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.ai.core.MemoryWindow;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-user memory on the phone, as plain text: the last 3 question/answer pairs from the last hour
 * (see {@link MemoryWindow}). Older pairs are dropped when a new one is saved.
 */
public final class ConversationMemory {

    private static final String PREFS = "conuse_ai_memory";

    private ConversationMemory() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static List<MemoryWindow.Turn> load(String key) {
        List<MemoryWindow.Turn> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs().getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new MemoryWindow.Turn(o.optString("q"), o.optString("a"), o.optLong("t")));
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public static List<MemoryWindow.Turn> visible(String key, long now) {
        return MemoryWindow.visible(load(key), now);
    }

    public static void add(String key, String question, String answer, long now) {
        List<MemoryWindow.Turn> list = MemoryWindow.append(load(key), new MemoryWindow.Turn(question, answer, now));
        JSONArray arr = new JSONArray();
        try {
            for (MemoryWindow.Turn t : list) {
                arr.put(new JSONObject().put("q", t.question).put("a", t.answer).put("t", t.time));
            }
        } catch (Exception ignore) {
        }
        prefs().edit().putString(key, arr.toString()).apply();
    }

    public static void clear(String key) {
        prefs().edit().remove(key).apply();
    }
}

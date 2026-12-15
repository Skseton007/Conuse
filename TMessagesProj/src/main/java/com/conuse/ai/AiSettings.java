/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.ai.core.PromptBuilder;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * All auto-reply settings (prefs file {@value #PREFS}). Text only, no secrets. Chat-level entries
 * use the key "account:userId"; channel and payment settings are per account.
 */
public final class AiSettings {

    static final String PREFS = "conuse_ai";

    public static final String DEFAULT_BOT_LINE = "I'm the team's automated assistant.";
    public static final int DEFAULT_RESUME_MIN = 60;

    private AiSettings() {
    }

    static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String chatKey(int account, long userId) {
        return account + ":" + userId;
    }

    // ---- talk language of the AI Instructions screen (BCP-47 tag, e.g. "bn-BD"); empty = not chosen yet

    public static String talkLanguage() {
        return prefs().getString("talk_lang", "");
    }

    public static void setTalkLanguage(String tag) {
        prefs().edit().putString("talk_lang", tag == null ? "" : tag).apply();
    }

    // ---- switches

    /** Master switch. OFF by default: nothing is ever sent until the user turns it on. */
    public static boolean isMasterOn() {
        return prefs().getBoolean("master", false);
    }

    public static void setMasterOn(boolean on) {
        prefs().edit().putBoolean("master", on).apply();
    }

    public static boolean pauseWhenOwnerReplies() {
        return prefs().getBoolean("pause_on_owner", true);
    }

    public static void setPauseWhenOwnerReplies(boolean on) {
        prefs().edit().putBoolean("pause_on_owner", on).apply();
    }

    /** Minutes after which a paused chat resumes by itself; 0 = only when the user resumes it. */
    public static int resumeAfterMinutes() {
        return prefs().getInt("resume_after_min", DEFAULT_RESUME_MIN);
    }

    public static void setResumeAfterMinutes(int minutes) {
        prefs().edit().putInt("resume_after_min", Math.max(0, minutes)).apply();
    }

    /** Photos, files, stickers: flag the chat instead of replying (default ON). */
    public static boolean flagMedia() {
        return prefs().getBoolean("flag_media", true);
    }

    public static void setFlagMedia(boolean on) {
        prefs().edit().putBoolean("flag_media", on).apply();
    }

    /** Answer "are you a bot?" honestly with {@link #botLine()} and flag the chat (default ON). */
    public static boolean botHonesty() {
        return prefs().getBoolean("bot_honesty", true);
    }

    public static void setBotHonesty(boolean on) {
        prefs().edit().putBoolean("bot_honesty", on).apply();
    }

    public static String botLine() {
        String s = prefs().getString("bot_line", DEFAULT_BOT_LINE);
        return s == null || s.trim().isEmpty() ? DEFAULT_BOT_LINE : s.trim();
    }

    public static void setBotLine(String line) {
        prefs().edit().putString("bot_line", line == null ? "" : line.trim()).apply();
    }

    // ---- instructions ("training")

    public static String instructions() {
        return prefs().getString("instructions", "");
    }

    public static void setInstructions(String text) {
        prefs().edit().putString("instructions", text == null ? "" : text).apply();
    }

    /** One earlier version of the instructions. */
    public static final class InstructionVersion {
        public final long time;
        public final String text;

        InstructionVersion(long time, String text) {
            this.time = time;
            this.text = text;
        }
    }

    private static final int HISTORY_MAX = 20;

    /**
     * Saves new instructions and keeps the previous text in the history (last 20), so the owner can go
     * back. Same "instructions" pref auto-reply reads; the history is extra (2026-12-10).
     */
    public static void saveInstructions(String text) {
        String old = instructions();
        String now = text == null ? "" : text;
        if (old.equals(now)) {
            return;
        }
        JSONArray out = new JSONArray();
        try {
            if (!old.trim().isEmpty()) {
                out.put(new JSONObject().put("t", System.currentTimeMillis()).put("text", old));
            }
            JSONArray arr = new JSONArray(prefs().getString("instructions_history", "[]"));
            for (int i = 0; i < arr.length() && out.length() < HISTORY_MAX; i++) {
                out.put(arr.getJSONObject(i));
            }
        } catch (Exception ignore) {
        }
        prefs().edit().putString("instructions", now).putString("instructions_history", out.toString()).apply();
    }

    /** Earlier versions, newest first. */
    public static List<InstructionVersion> instructionsHistory() {
        List<InstructionVersion> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs().getString("instructions_history", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new InstructionVersion(o.optLong("t"), o.optString("text")));
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public static List<PromptBuilder.Example> examples() {
        List<PromptBuilder.Example> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs().getString("examples", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new PromptBuilder.Example(o.optString("q"), o.optString("a")));
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public static void setExamples(List<PromptBuilder.Example> examples) {
        JSONArray arr = new JSONArray();
        try {
            for (PromptBuilder.Example e : examples) {
                arr.put(new JSONObject().put("q", e.question).put("a", e.answer));
            }
        } catch (Exception ignore) {
        }
        prefs().edit().putString("examples", arr.toString()).apply();
    }

    // ---- per chat

    private static Set<String> set(String name) {
        return new HashSet<>(prefs().getStringSet(name, new HashSet<>()));
    }

    private static void toggleIn(String name, String key, boolean present) {
        Set<String> s = set(name);
        if (present) {
            s.add(key);
        } else {
            s.remove(key);
        }
        prefs().edit().putStringSet(name, s).apply();
    }

    /** Per-chat switch (ON unless the user turned it off for this chat). */
    public static boolean isChatEnabled(int account, long userId) {
        return !set("chat_off").contains(chatKey(account, userId));
    }

    public static void setChatEnabled(int account, long userId, boolean enabled) {
        toggleIn("chat_off", chatKey(account, userId), !enabled);
    }

    public static boolean isBlocked(int account, long userId) {
        return set("blocked").contains(chatKey(account, userId));
    }

    public static void setBlocked(int account, long userId, boolean blocked) {
        toggleIn("blocked", chatKey(account, userId), blocked);
    }

    public static Set<String> blockedKeys() {
        return set("blocked");
    }

    /** Time until which the engine is paused for this chat (0 = not paused, Long.MAX_VALUE = until resumed). */
    public static long pausedUntil(int account, long userId) {
        return prefs().getLong("paused_" + chatKey(account, userId), 0);
    }

    public static boolean isPaused(int account, long userId, long now) {
        return pausedUntil(account, userId) > now;
    }

    public static void pause(int account, long userId, long now) {
        int min = resumeAfterMinutes();
        long until = min <= 0 ? Long.MAX_VALUE : now + min * 60_000L;
        prefs().edit().putLong("paused_" + chatKey(account, userId), until).apply();
    }

    public static void resume(int account, long userId) {
        prefs().edit().remove("paused_" + chatKey(account, userId)).apply();
    }

    // ---- channels the AI may use (per account)

    public static Set<Long> allowedChannels(int account) {
        Set<Long> out = new HashSet<>();
        for (String s : set("allowed_channels_" + account)) {
            try {
                out.add(Long.parseLong(s));
            } catch (NumberFormatException ignore) {
            }
        }
        return out;
    }

    public static void setChannelAllowed(int account, long channelId, boolean allowed) {
        toggleIn("allowed_channels_" + account, String.valueOf(channelId), allowed);
    }

    /** Topic → channel post mapping. */
    public static final class Knowledge {
        public String topic = "";
        public long channelId;
        public int messageId;
        public String link = "";
    }

    public static List<Knowledge> knowledge(int account) {
        List<Knowledge> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs().getString("knowledge_" + account, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Knowledge k = new Knowledge();
                k.topic = o.optString("topic");
                k.channelId = o.optLong("channel");
                k.messageId = o.optInt("msg");
                k.link = o.optString("link");
                out.add(k);
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public static void setKnowledge(int account, List<Knowledge> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Knowledge k : list) {
                arr.put(new JSONObject().put("topic", k.topic).put("channel", k.channelId).put("msg", k.messageId).put("link", k.link));
            }
        } catch (Exception ignore) {
        }
        prefs().edit().putString("knowledge_" + account, arr.toString()).apply();
    }

    /**
     * Where payment details are read from: a dialog (Saved Messages = own user id, or -channelId)
     * and a message id there; message id 0 means "the pinned message". peer 0 = not set.
     */
    public static long paymentPeer(int account) {
        return prefs().getLong("pay_peer_" + account, 0);
    }

    public static int paymentMessageId(int account) {
        return prefs().getInt("pay_msg_" + account, 0);
    }

    public static String paymentLabel(int account) {
        return prefs().getString("pay_label_" + account, "");
    }

    public static void setPaymentSource(int account, long peer, int messageId, String label) {
        prefs().edit().putLong("pay_peer_" + account, peer).putInt("pay_msg_" + account, messageId)
                .putString("pay_label_" + account, label == null ? "" : label).apply();
    }
}

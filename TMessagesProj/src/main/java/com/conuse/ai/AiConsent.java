/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.ai.core.Consent;

import org.telegram.messenger.ApplicationLoader;

/**
 * Per-chat AI consent (Telegram API Terms 1.5 + Content Licensing terms: chat content may be used by
 * an AI only with each person's explicit, informed consent for that chat). Nothing from a chat is sent
 * to an AI provider until that person answered YES to the consent question; "STOP AI" or NO takes it
 * back. Stored in prefs {@code conuse_ai} (part of backups), keys {@code consent_<account>:<user>}.
 */
public final class AiConsent {

    /** Consent question sent, no answer yet. */
    public static final int ASKED = 4;

    private static final int MAX_PENDING = 1500;

    private AiConsent() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("conuse_ai", Context.MODE_PRIVATE);
    }

    /** {@link Consent#NONE}, {@link #ASKED}, {@link Consent#YES} or {@link Consent#NO}. */
    public static int state(int account, long userId) {
        String v = prefs().getString("consent_" + AiSettings.chatKey(account, userId), "");
        if (v.startsWith("yes")) {
            return Consent.YES;
        }
        if (v.startsWith("no")) {
            return Consent.NO;
        }
        if (v.startsWith("asked")) {
            return ASKED;
        }
        return Consent.NONE;
    }

    /** When the current state was set (0 = never). */
    public static long since(int account, long userId) {
        String v = prefs().getString("consent_" + AiSettings.chatKey(account, userId), "");
        int i = v.indexOf(':');
        try {
            return i < 0 ? 0 : Long.parseLong(v.substring(i + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static void set(int account, long userId, int state) {
        String key = "consent_" + AiSettings.chatKey(account, userId);
        SharedPreferences.Editor e = prefs().edit();
        if (state == Consent.NONE) {
            e.remove(key);
        } else {
            String s = state == Consent.YES ? "yes" : state == Consent.NO ? "no" : "asked";
            e.putString(key, s + ":" + System.currentTimeMillis());
        }
        if (state != ASKED) {
            e.remove("consent_pending_" + AiSettings.chatKey(account, userId));
        }
        e.apply();
    }

    /**
     * Whether this person's messages may go to an AI: they said YES, and the owner did not switch AI
     * off for the chat or block it.
     */
    public static boolean allowsAi(int account, long userId) {
        return state(account, userId) == Consent.YES && AiSettings.isChatEnabled(account, userId) && !AiSettings.isBlocked(account, userId);
    }

    /** Messages that arrived before they answered (kept on the phone only, answered after a YES). */
    public static void addPending(int account, long userId, String text) {
        String key = "consent_pending_" + AiSettings.chatKey(account, userId);
        String old = prefs().getString(key, "");
        String s = old.isEmpty() ? text : old + "\n" + text;
        if (s.length() > MAX_PENDING) {
            s = s.substring(s.length() - MAX_PENDING);
        }
        prefs().edit().putString(key, s).apply();
    }

    public static String takePending(int account, long userId) {
        String key = "consent_pending_" + AiSettings.chatKey(account, userId);
        String s = prefs().getString(key, "");
        prefs().edit().remove(key).apply();
        return s;
    }

    public static String text() {
        String s = prefs().getString("consent_text", "");
        return s.trim().isEmpty() ? Consent.DEFAULT_TEXT : s;
    }

    public static void setText(String text) {
        prefs().edit().putString("consent_text", text == null ? "" : text.trim()).apply();
    }

    public static String noLine() {
        return "No problem — I'll answer you personally.";
    }

    public static String stopLine() {
        return "Okay — AI replies are off for this chat. I'll answer you personally.";
    }

    /** The owner read and accepted the AI disclosure screen (needed before any AI switch goes on). */
    public static boolean disclosureAccepted() {
        return prefs().getBoolean("ai_disclosure_ok", false);
    }

    public static void acceptDisclosure() {
        prefs().edit().putBoolean("ai_disclosure_ok", true).apply();
    }
}

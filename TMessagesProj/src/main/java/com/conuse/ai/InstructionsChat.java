/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import com.conuse.ai.provider.ProviderClient;
import com.conuse.ai.provider.ProviderPool;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;

import java.util.ArrayList;
import java.util.List;

/**
 * Two-way talk for the AI instructions (2026-12-10): the owner says or types something, the AI answers
 * back (repeats it to confirm, asks when something is unclear, warns about clashes or risks) and keeps
 * a DRAFT of the full instructions. Nothing is saved here: the screen saves the draft only after the
 * owner's yes ("haan / save") or the Save button. Uses the same keys and failover as auto-reply.
 */
public final class InstructionsChat {

    /** One line of the conversation. */
    public static final class Turn {
        public final boolean owner;
        public final String text;

        public Turn(boolean owner, String text) {
            this.owner = owner;
            this.text = text == null ? "" : text;
        }
    }

    /** What the AI answered. */
    public static final class Reply {
        public boolean ok;
        public String error = "";
        /** Short answer shown in the chat and spoken in voice mode. */
        public String say = "";
        /** Full updated instructions, or empty when this turn changed nothing. */
        public String draft = "";
        /** The owner clearly confirmed saving the current draft. */
        public boolean save;
        public final List<String> warnings = new ArrayList<>();
    }

    static final String SYSTEM =
            "You help a business owner set up the INSTRUCTIONS that an auto-reply assistant follows when it answers Telegram customers for them.\n"
                    + "You talk WITH the owner, like a short phone call. The owner types or speaks (speech-to-text: expect small recognition errors). They may use any language (Bengali, Hindi, Hinglish, Urdu, English…).\n"
                    + "Rules:\n"
                    + "1. Answer in the owner's language and style, in that language's own script (Hinglish in Latin letters if they write Hinglish, Bengali in Bengali script, Hindi in Devanagari…). Your 'say' is read aloud by a voice: 1-3 short, natural spoken sentences, no markdown, no lists, no emojis.\n"
                    + "2. When the owner gives information or a rule, repeat it back in your own words to confirm and ask if you should add it. Example: owner 'mera naam Seton hai' -> 'Haan, aapka naam Seton hai. Ise instructions me jod dun?'\n"
                    + "3. Put every confirmed or newly given fact into DRAFT: the full updated instruction document (keep everything still valid, update changed facts, remove duplicates, short headings like Name, Style, Prices, Timing, Don't do). Keep exact numbers, names and links. Never invent facts.\n"
                    + "4. If something is unclear, incomplete or ambiguous, ask ONE short question instead of guessing.\n"
                    + "5. Warn early (in 'warnings' and briefly in 'say') when: a new rule clashes with an existing one, the document gets very long or unclear, important info is missing (for example a price without currency, timing without days), or a rule could hurt auto-replies (promising refunds, sharing private data or payment details, rude tone, claiming to be human).\n"
                    + "6. 'save' is true ONLY when the owner's LATEST message clearly agrees to save (haan, yes, save, theek hai save karo, ok kar do, hya, ji, the same in any language) after you offered to save. Otherwise false. When save is true, 'say' confirms it is saved.\n"
                    + "7. When the owner seems done, offer: show a one-line summary and ask whether to save (for example 'Save kar dun?'), in the owner's language.\n"
                    + "Answer ONLY with JSON, no other text: {\"say\": \"...\", \"draft\": \"<full updated document, or empty if nothing changed>\", \"save\": false, \"warnings\": [\"...\"]}";

    private InstructionsChat() {
    }

    /** The system prompt; with a chosen talk language the AI's 'say' must be in it (the draft keeps its own language). */
    static String systemFor(String talkLanguage) {
        if (talkLanguage == null || talkLanguage.trim().isEmpty()) {
            return SYSTEM;
        }
        return SYSTEM + "\nThe owner chose to TALK in " + talkLanguage.trim() + ": always write 'say' and 'warnings' in "
                + talkLanguage.trim() + ", in its own script, even if a message comes out mixed (speech-to-text). "
                + "Write the DRAFT in the language the owner wants the customers to be answered in; if unsure, keep the draft's current language.";
    }

    /**
     * Sends the conversation to the AI. {@code saved} = instructions auto-reply uses now, {@code draft} =
     * the current unsaved draft (null/empty = none). Runs in the background; the callback is on the UI thread.
     */
    public static void send(String saved, String draft, List<Turn> turns, TelegramBridge.Done<Reply> done) {
        send(saved, draft, turns, null, done);
    }

    /** Same, with the language the owner chose to talk in (English name, e.g. "Bengali (Bangladesh)"); null = any. */
    public static void send(String saved, String draft, List<Turn> turns, String talkLanguage, TelegramBridge.Done<Reply> done) {
        ProviderClient.Request req = new ProviderClient.Request();
        req.system = systemFor(talkLanguage);
        req.messages.add(new ProviderClient.Message(true, buildPrompt(saved, draft, turns)));
        req.maxTokens = 3000;
        req.temperature = 0.3;
        req.readTimeoutMs = 60_000;
        ProviderPool.EXECUTOR.execute(() -> {
            Reply r = new Reply();
            try {
                ProviderPool.Outcome out = ProviderPool.complete(req, false);
                if (!out.ok) {
                    r.error = out.lastError();
                } else {
                    parse(out.result.text, r);
                }
            } catch (Throwable e) {
                r.error = String.valueOf(e.getMessage());
            }
            AndroidUtilities.runOnUIThread(() -> done.run(r));
        });
    }

    static String buildPrompt(String saved, String draft, List<Turn> turns) {
        StringBuilder b = new StringBuilder();
        b.append("SAVED INSTRUCTIONS (what auto-reply uses now):\n")
                .append(saved == null || saved.trim().isEmpty() ? "(empty)" : saved.trim()).append("\n\n");
        if (draft != null && !draft.trim().isEmpty()) {
            b.append("CURRENT DRAFT (not saved yet):\n").append(draft.trim()).append("\n\n");
        }
        b.append("CONVERSATION SO FAR (last line is the owner's newest message):\n");
        int from = Math.max(0, turns.size() - 30); // keep the request small
        for (int i = from; i < turns.size(); i++) {
            Turn t = turns.get(i);
            b.append(t.owner ? "Owner: " : "You: ").append(t.text).append('\n');
        }
        return b.toString();
    }

    /** Reads the model's JSON answer; tolerant of text around it. Package-private for tests. */
    static void parse(String text, Reply r) {
        String t = text == null ? "" : text.trim();
        int a = t.indexOf('{');
        int z = t.lastIndexOf('}');
        if (a >= 0 && z > a) {
            try {
                JSONObject o = new JSONObject(t.substring(a, z + 1));
                r.say = o.optString("say", "").trim();
                r.draft = o.optString("draft", "").trim();
                r.save = o.optBoolean("save", false);
                JSONArray w = o.optJSONArray("warnings");
                if (w != null) {
                    for (int i = 0; i < w.length(); i++) {
                        String s = w.optString(i, "").trim();
                        if (!s.isEmpty()) {
                            r.warnings.add(s);
                        }
                    }
                }
                r.ok = !r.say.isEmpty() || !r.draft.isEmpty();
                if (!r.ok) {
                    r.error = "The model returned an empty answer";
                }
                return;
            } catch (Exception ignore) {
            }
        }
        if (!t.isEmpty() && t.indexOf('{') < 0) {
            r.say = t; // plain text answer: show it, change nothing
            r.ok = true;
            return;
        }
        r.error = "The model did not answer in the expected format. Try again.";
    }
}

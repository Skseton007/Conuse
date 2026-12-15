/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import com.conuse.ai.provider.ProviderClient;
import com.conuse.ai.provider.ProviderPool;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;

import java.util.List;

/**
 * Voice training: merges what the owner said into the instructions with one AI call and may ask
 * one clarifying question back. The owner then accepts or undoes the new text on screen.
 */
public final class InstructionsTrainer {

    public static final class Result {
        public boolean ok;
        public String instructions = "";
        public String question = "";
        public String error = "";
    }

    /** One line of the clarifying back-and-forth: question from the AI, answer from the owner. */
    public static final class Exchange {
        public final String question;
        public final String answer;

        public Exchange(String question, String answer) {
            this.question = question == null ? "" : question;
            this.answer = answer == null ? "" : answer;
        }
    }

    private static final String SYSTEM =
            "You maintain the instruction document of an assistant that answers Telegram customers on behalf of the owner.\n"
                    + "The owner dictates notes by voice (speech-to-text: expect small recognition errors; notes may be English, Hindi or Hinglish).\n"
                    + "Merge the owner's new note into the document:\n"
                    + "- keep everything that is still valid; update facts that changed; remove contradictions and duplicates;\n"
                    + "- organise it under short headings with short lines (e.g. Style, Courses, Prices, Common questions, Payment, What to share);\n"
                    + "- keep the owner's exact numbers, names and links;\n"
                    + "- never add facts the owner did not give.\n"
                    + "If something important is unclear or missing, ask ONE short clarifying question, otherwise leave it empty.\n"
                    + "Answer ONLY with JSON, no other text: {\"instructions\": \"<the full updated document>\", \"question\": \"<one short question or empty>\"}";

    private InstructionsTrainer() {
    }

    /** Runs in the background; the callback comes on the UI thread. */
    public static void merge(String current, List<Exchange> conversation, String note, TelegramBridge.Done<Result> done) {
        StringBuilder user = new StringBuilder();
        user.append("CURRENT DOCUMENT:\n").append(current == null || current.trim().isEmpty() ? "(empty)" : current.trim()).append("\n\n");
        if (conversation != null && !conversation.isEmpty()) {
            user.append("EARLIER CLARIFYING QUESTIONS AND THE OWNER'S ANSWERS:\n");
            for (Exchange e : conversation) {
                user.append("You asked: ").append(e.question).append('\n').append("Owner: ").append(e.answer).append('\n');
            }
            user.append('\n');
        }
        user.append("OWNER'S NEW NOTE:\n").append(note == null ? "" : note.trim());

        ProviderClient.Request req = new ProviderClient.Request();
        req.system = SYSTEM;
        req.messages.add(new ProviderClient.Message(true, user.toString()));
        req.maxTokens = 3000;
        req.temperature = 0.2;
        req.readTimeoutMs = 60_000;
        ProviderPool.EXECUTOR.execute(() -> {
            ProviderPool.Outcome out = ProviderPool.complete(req, false);
            Result r = new Result();
            if (!out.ok) {
                r.error = out.lastError();
            } else {
                parse(out.result.text, r);
            }
            AndroidUtilities.runOnUIThread(() -> done.run(r));
        });
    }

    static void parse(String text, Result r) {
        String t = text == null ? "" : text.trim();
        int a = t.indexOf('{');
        int b = t.lastIndexOf('}');
        if (a >= 0 && b > a) {
            try {
                JSONObject o = new JSONObject(t.substring(a, b + 1));
                r.instructions = o.optString("instructions", "").trim();
                r.question = o.optString("question", "").trim();
                r.ok = !r.instructions.isEmpty();
                if (!r.ok) {
                    r.error = "The model returned an empty document";
                }
                return;
            } catch (Exception ignore) {
            }
        }
        r.error = "The model did not answer in the expected format. Try again.";
    }
}

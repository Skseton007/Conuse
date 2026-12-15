/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;
import android.database.Cursor;

import com.conuse.ai.provider.AiKeys;
import com.conuse.ai.provider.ProviderClient;
import com.conuse.ai.provider.ProviderPool;
import com.conuse.channels.Tg;
import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.NameFill;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The CRM's AI work, done ONLY while Conuse is open, in small batches, with the owner's existing
 * AI keys: reminder texts written in advance, conversation summaries, AI tags (off by default)
 * and a complaint / promise check. Nothing here runs at send time or in the background.
 */
public final class CrmAi {

    public interface Done {
        void run(String error);
    }

    private interface Text {
        void run(String transcript);
    }

    private static boolean batchRunning;
    private static long lastBatch;

    private CrmAi() {
    }

    private static boolean foreground() {
        return !ApplicationLoader.mainInterfacePaused && !ApplicationLoader.mainInterfaceStopped;
    }

    public static boolean available() {
        try {
            return AiKeys.hasUsableKey();
        } catch (Throwable t) {
            return false;
        }
    }

    /** UI thread: fetch the last {@code limit} messages as "Customer:/Me:" lines (oldest first). */
    private static void transcript(int acc, long uid, int limit, Done error, Text ok) {
        if (acc < 0) {
            error.run("Test person: no chat.");
            return;
        }
        // Telegram API Terms 1.5: a chat goes to an AI only after that person said YES to AI replies
        if (!com.conuse.ai.AiConsent.allowsAi(acc, uid)) {
            error.run("This person has not allowed AI (no YES to the consent question), so nothing was sent to the AI.");
            return;
        }
        final int max = Math.min(limit, 10); // minimum text: the last 10 messages at most
        Crm.IO.execute(() -> {
            TLRPC.User u = MessagesController.getInstance(acc).getUser(uid);
            if (u == null) {
                u = MessagesStorage.getInstance(acc).getUserSync(uid);
            }
            TLRPC.User user = u;
            AndroidUtilities.runOnUIThread(() -> {
                if (user != null) {
                    MessagesController.getInstance(acc).putUser(user, true);
                }
                TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
                req.peer = MessagesController.getInstance(acc).getInputPeer(uid);
                req.limit = max;
                if (req.peer == null || req.peer instanceof TLRPC.TL_inputPeerEmpty) {
                    error.run("Chat not loaded yet — open it once, then try again.");
                    return;
                }
                Tg.read(acc, req, (response, err) -> {
                    if (!(response instanceof TLRPC.messages_Messages)) {
                        error.run(err == null ? "Could not read the chat." : "Could not read the chat: " + err.text);
                        return;
                    }
                    List<TLRPC.Message> ms = ((TLRPC.messages_Messages) response).messages;
                    StringBuilder b = new StringBuilder();
                    for (int i = ms.size() - 1; i >= 0; i--) {
                        TLRPC.Message m = ms.get(i);
                        String t = m.message == null || m.message.isEmpty() ? (m.media != null ? "[attachment]" : "") : m.message;
                        if (t.isEmpty()) {
                            continue;
                        }
                        if (t.length() > 500) {
                            t = t.substring(0, 500) + "…";
                        }
                        b.append(m.out ? "Me: " : "Customer: ").append(com.conuse.ai.core.Consent.redact(t.replace('\n', ' '))).append('\n');
                    }
                    ok.run(b.toString());
                });
            });
        });
    }

    private static String call(String system, String user, int maxTokens) {
        ProviderClient.Request req = new ProviderClient.Request();
        req.system = system;
        req.messages.add(new ProviderClient.Message(true, user));
        req.maxTokens = maxTokens;
        req.temperature = 0.3;
        ProviderPool.Outcome o = ProviderPool.complete(req, false);
        if (!o.ok || o.result == null || o.result.text == null) {
            throw new RuntimeException(o.lastError());
        }
        return o.result.text.trim();
    }

    // ------------------------------------------------------------------ summary

    /** UI thread. 2-3 lines: what they asked, where it stopped. Saved on the card. */
    public static void summarize(int acc, long uid, Done done) {
        if (!available()) {
            done.run("No AI key yet — add one in Settings → Conuse → Auto-reply and AI.");
            return;
        }
        transcript(acc, uid, 40, done, text -> ProviderPool.EXECUTOR.execute(() -> {
            try {
                String s = call("You help a course seller manage Telegram customers. Summarize the chat in 2-3 short lines, in the language the "
                        + "customer uses: what the customer asked or wants (course, price, payment), and exactly where the conversation stopped "
                        + "(who must answer next and about what). No greeting, no advice.", text.isEmpty() ? "(empty chat)" : text, 300);
                Crm.IO.execute(() -> {
                    ContentValues v = new ContentValues();
                    v.put("summary", s);
                    v.put("summary_ts", System.currentTimeMillis());
                    CrmDb.get().update(acc, uid, v);
                    CrmUi.changed();
                });
                AndroidUtilities.runOnUIThread(() -> done.run(null));
            } catch (Throwable e) {
                AndroidUtilities.runOnUIThread(() -> done.run("AI error: " + e.getMessage()));
            }
        }));
    }

    // ------------------------------------------------------------------ reminders written ahead

    /**
     * While the app is open: writes the AI reminder text for every reminder due in the next 3 days
     * that has none yet (at most 15 per batch). At send time only the saved text is used.
     */
    public static void prepareReminders() {
        if (!CrmPrefs.remindersOn() || !CrmPrefs.useAiText() || !available() || !foreground()) {
            return;
        }
        Crm.IO.execute(() -> {
            int[] o = CrmPrefs.reminderOffsets();
            long unit = CrmPrefs.reminderUnitMs();
            StringBuilder due = new StringBuilder("rem_anchor + CASE rem_stage");
            for (int i = 0; i < o.length; i++) {
                due.append(" WHEN ").append(i).append(" THEN ").append(o[i] * unit);
            }
            due.append(" END");
            long horizon = System.currentTimeMillis() + Math.max(3 * CrmTime.DAY, 30 * unit);
            int mask = CrmDb.F_EXCLUDED | CrmDb.F_BLOCKED | CrmDb.F_REFUSED | CrmDb.F_PURCHASED;
            List<long[]> todo = new ArrayList<>();
            int[] slots = Crm.trackedSlots();
            if (slots.length == 0) {
                return;
            }
            StringBuilder in = new StringBuilder();
            for (int a : slots) {
                in.append(in.length() == 0 ? "" : ",").append(a);
            }
            try (Cursor c = CrmDb.get().getReadableDatabase().rawQuery("SELECT acc, uid, rem_stage FROM person WHERE rem_anchor>0 AND rem_stage<" + o.length
                    + " AND ai_stage<>rem_stage AND (flags & " + mask + ")=0 AND acc IN (" + in + ") AND " + due + " < ? ORDER BY " + due + " LIMIT 15",
                    CrmDb.args(horizon))) {
                while (c.moveToNext()) {
                    todo.add(new long[]{c.getInt(0), c.getLong(1), c.getInt(2)});
                }
            }
            AndroidUtilities.runOnUIThread(() -> writeNext(todo, 0));
        });
    }

    private static void writeNext(List<long[]> todo, int i) {
        if (i >= todo.size() || !foreground()) {
            return;
        }
        int acc = (int) todo.get(i)[0];
        long uid = todo.get(i)[1];
        int stage = (int) todo.get(i)[2];
        transcript(acc, uid, 20, err -> AndroidUtilities.runOnUIThread(() -> writeNext(todo, i + 1), 400), text -> ProviderPool.EXECUTOR.execute(() -> {
            try {
                CrmDb.Person p = CrmDb.get().person(acc, uid);
                String first = p == null ? "" : NameFill.firstName(p.first, p.name);
                String s = call("You write ONE short, warm follow-up message from a course seller to a customer who went quiet. Write it in the "
                                + "customer's language and style (Hindi, Hinglish, Bangla, English…). Refer to what they asked about. Start with a friendly "
                                + "greeting that uses the placeholder {name} where their name goes (e.g. 'Namaste {name} ji'); the app fills it in. "
                                + "1-3 sentences, no pressure, no made-up prices, discounts or links. This is follow-up number " + (stage + 1) + ". "
                                + "Reply with the message text only.",
                        text.isEmpty() ? "(no messages)" : text, 250);
                // the name never goes to the AI: filled in here
                String clean = s.replaceAll("^\"|\"$", "").trim().replace("{name}", first).replace("  ", " ").replace(" ,", ",");
                if (!clean.isEmpty() && clean.length() < 700) {
                    Crm.IO.execute(() -> {
                        ContentValues v = new ContentValues();
                        v.put("ai_text", clean);
                        v.put("ai_stage", stage);
                        CrmDb.get().update(acc, uid, v);
                    });
                }
            } catch (Throwable ignore) {
            }
            AndroidUtilities.runOnUIThread(() -> writeNext(todo, i + 1), 400);
        }));
    }

    // ------------------------------------------------------------------ AI checks (tags, complaints, promises)

    /**
     * While the app is open, at most every 30 min: people who wrote in the last 2 days and were not
     * checked since, at most 12. AI tags only when "AI tagging" is on; complaint + promise always
     * (when an AI key exists).
     */
    public static void checkRecent() {
        if (!available() || !foreground() || batchRunning || System.currentTimeMillis() - lastBatch < 30 * CrmTime.MIN) {
            return;
        }
        batchRunning = true;
        lastBatch = System.currentTimeMillis();
        Crm.IO.execute(() -> {
            List<long[]> todo = new ArrayList<>();
            int[] slots = Crm.trackedSlots();
            StringBuilder in = new StringBuilder();
            for (int a : slots) {
                in.append(in.length() == 0 ? "" : ",").append(a);
            }
            if (in.length() > 0) {
                try (Cursor c = CrmDb.get().getReadableDatabase().rawQuery("SELECT acc, uid FROM person WHERE last_in>? AND last_in>ai_check AND (flags & "
                        + CrmDb.F_BLOCKED + ")=0 AND acc IN (" + in + ") ORDER BY last_in DESC LIMIT 12", CrmDb.args(System.currentTimeMillis() - 2 * CrmTime.DAY))) {
                    while (c.moveToNext()) {
                        todo.add(new long[]{c.getInt(0), c.getLong(1)});
                    }
                }
            }
            List<CrmDb.Tag> tags = CrmDb.get().tags(false);
            AndroidUtilities.runOnUIThread(() -> checkNext(todo, 0, tags));
        });
    }

    private static void checkNext(List<long[]> todo, int i, List<CrmDb.Tag> tags) {
        if (i >= todo.size() || !foreground()) {
            batchRunning = false;
            return;
        }
        int acc = (int) todo.get(i)[0];
        long uid = todo.get(i)[1];
        transcript(acc, uid, 15, err -> AndroidUtilities.runOnUIThread(() -> checkNext(todo, i + 1, tags), 400), text -> ProviderPool.EXECUTOR.execute(() -> {
            try {
                StringBuilder names = new StringBuilder();
                for (CrmDb.Tag t : tags) {
                    if (t.id != CrmDb.TAG_PURCHASED) {
                        names.append(names.length() == 0 ? "" : ", ").append('"').append(t.name).append('"');
                    }
                }
                String s = call("You classify a course seller's Telegram chat. Answer ONLY with JSON: {\"tags\":[...], \"complaint\":true|false, "
                        + "\"promise\":null or {\"text\":\"...\",\"in_days\":n,\"by_me\":true|false}, \"course\":\"course the customer wants or empty\"}. "
                        + "tags: choose from [" + names + "] only what clearly fits now. complaint: the CUSTOMER is angry or complaining. "
                        + "promise: someone promised to do something on a later day (e.g. 'I'll pay tomorrow').", text.isEmpty() ? "(no messages)" : text, 250);
                int a = s.indexOf('{'), b = s.lastIndexOf('}');
                JSONObject j = new JSONObject(a >= 0 && b > a ? s.substring(a, b + 1) : s);
                Crm.IO.execute(() -> apply(acc, uid, j, tags));
            } catch (Throwable ignore) {
                Crm.IO.execute(() -> markChecked(acc, uid));
            }
            AndroidUtilities.runOnUIThread(() -> checkNext(todo, i + 1, tags), 400);
        }));
    }

    private static void markChecked(int acc, long uid) {
        ContentValues v = new ContentValues();
        v.put("ai_check", System.currentTimeMillis());
        CrmDb.get().update(acc, uid, v);
    }

    private static void apply(int acc, long uid, JSONObject j, List<CrmDb.Tag> tags) {
        CrmDb db = CrmDb.get();
        markChecked(acc, uid);
        if (j.optBoolean("complaint")) {
            db.setFlag(acc, uid, CrmDb.F_COMPLAINT, true);
        }
        JSONObject pr = j.optJSONObject("promise");
        if (pr != null && pr.optInt("in_days", -1) >= 0) {
            int days = Math.min(60, pr.optInt("in_days"));
            db.addPromise(acc, uid, pr.optString("text"), CrmTime.dayKey(CrmTime.addDays(System.currentTimeMillis(), days, null)), pr.optBoolean("by_me"),
                    System.currentTimeMillis());
        }
        String course = j.optString("course", "").trim();
        if (!course.isEmpty() && course.length() < 80) {
            CrmDb.Person p = db.person(acc, uid);
            if (p != null && !p.courses.toLowerCase(Locale.ROOT).contains(course.toLowerCase(Locale.ROOT))) {
                ContentValues v = new ContentValues();
                v.put("courses", p.courses.isEmpty() ? course : p.courses + ", " + course);
                db.update(acc, uid, v);
            }
        }
        if (CrmPrefs.aiTagging()) {
            JSONArray arr = j.optJSONArray("tags");
            if (arr != null) {
                for (int k = 0; k < arr.length(); k++) {
                    String name = arr.optString(k);
                    for (CrmDb.Tag t : tags) {
                        if (t.name.equalsIgnoreCase(name) && t.id != CrmDb.TAG_PURCHASED) {
                            db.setTag(acc, uid, t.id, true, true);
                        }
                    }
                }
            }
        }
        CrmUi.changed();
    }

    /** CRM opened: the light, app-open-only batches. */
    public static void onCrmOpened() {
        if (!CrmPrefs.enabled()) {
            return; // CRM switched off: no AI work at all
        }
        prepareReminders();
        checkRecent();
    }
}

/*
 * Conuse - unofficial Telegram client. GPL v2 or later.
 */
package com.conuse.crm;

import android.content.ContentValues;
import android.database.Cursor;
import android.os.SystemClock;

import com.conuse.crm.core.FreshCheck;
import com.conuse.crm.core.NameFill;
import com.conuse.crm.core.Retry;
import com.conuse.crm.core.RichText;
import com.conuse.crm.core.WelcomeRule;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The welcome message (rule: {@link WelcomeRule}). Every candidate is a row in the table "welcome" of
 * the CRM database first, so nothing is lost: a failed check, no internet, a Telegram limit or a
 * killed app only delay it. A row ends as SENT (Telegram confirmed the message) or SKIP with the reason.
 */
public final class Welcome {

    /** CHECK = ask the server whether it is due, SEND = due, WAIT = handed to Telegram, no confirmation yet. */
    public static final int CHECK = 0, SEND = 1, WAIT = 2, SENT = 3, SKIP = 4;

    private static final int PAGE = 50;
    private static final long CONFIRM_MS = 120_000;
    private static final long GAP_MS = 1_200;

    private static final class Row {
        int acc, state, tries;
        long uid, trigTs, nextAt;
        String why = "";

        String key() {
            return acc + ":" + uid;
        }
    }

    /** One welcome on its way (UI thread only). */
    private static final class Flight {
        Row row;
        String text;
        MessageObject message;
        String error;
        boolean finished;
        NotificationCenter.NotificationCenterDelegate observer;
    }

    private static final Map<String, Flight> flights = new HashMap<>();
    private static final Set<String> checking = new HashSet<>(); // UI thread
    private static final Set<Integer> watched = new HashSet<>(); // UI thread
    private static long lastSendAt; // UI thread
    private static final Runnable timer = Welcome::flush;

    private Welcome() {
    }

    // ------------------------------------------------------------------ where candidates come from

    /** UI thread, any app start: takes up what was left over and listens for "connected again". */
    public static void start() {
        try {
            if (!CrmPrefs.enabled()) {
                return;
            }
            since();
            for (int a : Crm.trackedSlots()) {
                if (watched.add(a)) {
                    NotificationCenter.getInstance(a).addObserver((id, account, args) -> {
                        if (ConnectionsManager.getInstance(account).getConnectionState() == ConnectionsManager.ConnectionStateConnected) {
                            retryNow();
                        }
                    }, NotificationCenter.didUpdateConnectionState);
                }
            }
            flush();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** Only messages from this moment on count: an update of the app never writes to old chats by itself. */
    private static long since() {
        long s = CrmPrefs.p().getLong("welcome_since", 0);
        if (s == 0) {
            s = System.currentTimeMillis();
            CrmPrefs.put("welcome_since", s);
        }
        return s;
    }

    /** UI thread: a message in a private chat, live or fetched later, read or unread. */
    public static void onIncoming(int account, long uid, int msgId, long ts) {
        if (!Crm.isTracked(account) || !CrmPrefs.welcomeOn() || msgId <= 0 || ts < since()) {
            return;
        }
        TLRPC.User user = MessagesController.getInstance(account).getUser(uid);
        if (user == null || user.bot || user.self || user.support || UserObject.isDeleted(user) || UserObject.isService(uid)
                || UserObject.isReplyUser(uid)) {
            return;
        }
        Crm.IO.execute(() -> {
            try {
                if (note(account, uid, msgId, ts)) {
                    flush();
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    /** On IO. True when a new candidate was written down. */
    private static boolean note(int account, long uid, int msgId, long ts) {
        android.database.sqlite.SQLiteDatabase db = CrmDb.get().getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("seen_id", msgId);
        v.put("seen_ts", ts);
        try (Cursor c = db.rawQuery("SELECT state, seen_id, seen_ts FROM welcome WHERE acc=? AND uid=?", CrmDb.args(account, uid))) {
            if (c.moveToFirst()) {
                if (c.getInt(1) >= msgId) {
                    return false; // the same message by another way
                }
                if (c.getInt(0) < SENT || ts - c.getLong(2) < WelcomeRule.SILENCE_MS) {
                    db.update("welcome", v, "acc=? AND uid=?", CrmDb.args(account, uid)); // same visit
                    return false;
                }
            }
        }
        v.put("acc", account);
        v.put("uid", uid);
        v.put("trig_ts", ts);
        v.put("state", CHECK);
        v.put("tries", 0);
        v.put("next_at", 0);
        v.put("why", "");
        v.put("done_ts", 0);
        db.insertWithOnConflict("welcome", null, v, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
        CrmSender.log("welcome: candidate uid=" + uid);
        return true;
    }

    /** Telegram skipped updates (long offline): the newest chats are read once to find who wrote meanwhile. */
    public static void onUpdatesSkipped(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            if (!Crm.isTracked(account) || !CrmPrefs.welcomeOn()) {
                return;
            }
            TLRPC.TL_messages_getDialogs req = new TLRPC.TL_messages_getDialogs();
            req.limit = 60;
            req.offset_peer = new TLRPC.TL_inputPeerEmpty();
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (!(response instanceof TLRPC.messages_Dialogs)) {
                    return;
                }
                TLRPC.messages_Dialogs d = (TLRPC.messages_Dialogs) response;
                MessagesController.getInstance(account).putUsers(d.users, false);
                for (TLRPC.Message m : d.messages) {
                    long dialog = MessageObject.getDialogId(m);
                    if (!m.out && DialogObject.isUserDialog(dialog) && !(m instanceof TLRPC.TL_messageService) && !(m instanceof TLRPC.TL_messageEmpty)) {
                        onIncoming(account, dialog, m.id, m.date * 1000L);
                    }
                }
            }));
        }, 8_000);
    }

    // ------------------------------------------------------------------ the queue

    /** When the queue wants to be woken (-1 = nothing open). On {@link Crm#IO}. */
    static long nextAt() {
        if (!CrmPrefs.enabled() || !CrmPrefs.welcomeOn()) {
            return -1;
        }
        try (Cursor c = CrmDb.get().getReadableDatabase().rawQuery("SELECT MIN(next_at) FROM welcome WHERE state<" + SENT, null)) {
            return c.moveToFirst() && !c.isNull(0) ? Math.max(1, c.getLong(0)) : -1;
        }
    }

    /** Internet is back / the owner resumed sending: open rows do not wait for their time. */
    static void retryNow() {
        Crm.IO.execute(() -> {
            try {
                CrmDb.get().getWritableDatabase().execSQL("UPDATE welcome SET next_at=0 WHERE state IN (" + CHECK + "," + SEND + ") AND next_at>0");
                flush();
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    /** Any thread: works on every row whose time has come, then sets the timer (and the CRM alarm) for the rest. */
    static void flush() {
        Crm.IO.execute(() -> {
            try {
                if (!CrmPrefs.enabled() || !CrmPrefs.welcomeOn()) {
                    return;
                }
                long now = System.currentTimeMillis();
                List<Row> rows = new ArrayList<>();
                try (Cursor c = CrmDb.get().getReadableDatabase().rawQuery("SELECT acc, uid, state, tries, trig_ts, next_at FROM welcome WHERE state<"
                        + SENT + " AND next_at<=? ORDER BY trig_ts LIMIT 40", CrmDb.args(now))) {
                    while (c.moveToNext()) {
                        Row r = new Row();
                        r.acc = c.getInt(0);
                        r.uid = c.getLong(1);
                        r.state = c.getInt(2);
                        r.tries = c.getInt(3);
                        r.trigTs = c.getLong(4);
                        rows.add(r);
                    }
                }
                for (Row r : rows) {
                    if (now - r.trigTs > WelcomeRule.GIVE_UP_MS) {
                        done(r, SKIP, "could not be sent for 3 days", 0, null);
                        continue;
                    }
                    if (!Crm.isTracked(r.acc)) {
                        if (UserConfig.getInstance(r.acc).isConfigLoaded()) {
                            later(r, r.state, "CRM is off for this account", WelcomeRule.wait(r.tries + 4), false);
                        }
                        continue;
                    }
                    // a crash or a lost answer must never leave the row without a next time
                    set(r, r.state, now + 60_000, r.tries, null);
                    // always a fresh look at the chat: the owner may have answered while this one waited
                    loadPerson(r);
                    AndroidUtilities.runOnUIThread(() -> check(r));
                }
                plan();
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    /** After a cold start the person may not be in memory yet; without them Telegram refuses the question. */
    private static void loadPerson(Row r) {
        if (MessagesController.getInstance(r.acc).getUser(r.uid) == null) {
            TLRPC.User u = MessagesStorage.getInstance(r.acc).getUserSync(r.uid);
            if (u != null) {
                MessagesController.getInstance(r.acc).putUser(u, true);
            }
        }
    }

    /** On IO: timer while the app runs; the CRM's exact alarm covers a sleeping phone. */
    private static void plan() {
        long at = nextAt();
        AndroidUtilities.runOnUIThread(() -> {
            AndroidUtilities.cancelRunOnUIThread(timer);
            if (at > 0) {
                AndroidUtilities.runOnUIThread(timer, Math.max(300, Math.min(at - System.currentTimeMillis(), 3_600_000L)));
            }
        });
        CrmSender.reschedule();
    }

    /** On IO. */
    private static void set(Row r, int state, long nextAt, int tries, String why) {
        ContentValues v = new ContentValues();
        v.put("state", state);
        v.put("next_at", nextAt);
        v.put("tries", tries);
        if (why != null) {
            v.put("why", why);
        }
        CrmDb.get().getWritableDatabase().update("welcome", v, "acc=? AND uid=? AND state<" + SENT, CrmDb.args(r.acc, r.uid));
    }

    /** Any thread: not now; tries again after {@code wait}. */
    private static void later(Row r, int state, String why, long wait, boolean count) {
        Crm.IO.execute(() -> {
            CrmSender.log("welcome: later uid=" + r.uid + " in " + wait / 1000 + " s: " + why);
            set(r, state, System.currentTimeMillis() + wait, r.tries + (count ? 1 : 0), why);
            plan();
            CrmUi.changed();
        });
    }

    /** Any thread: the end of this row. */
    private static void done(Row r, int state, String why, int msgId, String text) {
        Crm.IO.execute(() -> {
            try {
                long now = System.currentTimeMillis();
                ContentValues v = new ContentValues();
                v.put("state", state);
                v.put("why", why);
                v.put("done_ts", now);
                CrmDb.get().getWritableDatabase().update("welcome", v, "acc=? AND uid=?", CrmDb.args(r.acc, r.uid));
                if (text != null) {
                    CrmDb.Out o = new CrmDb.Out();
                    o.acc = r.acc;
                    o.uid = r.uid;
                    o.kind = CrmDb.K_WELCOME;
                    o.text = text;
                    o.status = state == SENT ? CrmDb.S_SENT : CrmDb.S_FAILED;
                    o.err = state == SENT ? "" : why;
                    o.msgId = msgId;
                    o.sent = now;
                    o.due = now;
                    CrmDb.get().addOut(o);
                }
                CrmSender.log("welcome: " + (state == SENT ? "SENT" : "skipped (" + why + ")") + " uid=" + r.uid + " after " + (now - r.trigTs) + " ms");
                CrmUi.changed();
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    // ------------------------------------------------------------------ is it due?

    /** UI thread: reads the chat on the server and decides. */
    private static void check(Row r) {
        Flight f = flights.get(r.key());
        if (f != null && !f.finished) {
            if (f.message != null && f.message.isSending()) {
                later(r, WAIT, "Telegram is still sending it", CONFIRM_MS, false);
                return;
            }
            drop(f); // no confirmation came: the chat itself tells whether it arrived
        }
        if (!checking.add(r.key())) {
            return;
        }
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = MessagesController.getInstance(r.acc).getInputPeer(r.uid);
        req.limit = PAGE;
        long self = UserConfig.getInstance(r.acc).getClientUserId();
        ConnectionsManager.getInstance(r.acc).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            checking.remove(r.key());
            if (!(response instanceof TLRPC.messages_Messages)) {
                String why = error == null || error.text == null ? "no answer from Telegram" : error.text;
                int secs = Retry.floodSeconds(why);
                later(r, CHECK, why, secs > 0 ? secs * 1000L + 1000 : WelcomeRule.wait(r.tries), true);
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            List<FreshCheck.Msg> page = new ArrayList<>();
            for (TLRPC.Message m : res.messages) {
                if (m != null && !(m instanceof TLRPC.TL_messageEmpty) && !(m instanceof TLRPC.TL_messageService)) {
                    page.add(new FreshCheck.Msg(m.id, m.out || m.from_id != null && m.from_id.user_id == self, m.date * 1000L, m.message));
                }
            }
            boolean whole = res.messages.size() < PAGE;
            Crm.IO.execute(() -> decide(r, page, whole));
        }));
    }

    /** On IO. */
    private static void decide(Row r, List<FreshCheck.Msg> page, boolean whole) {
        try {
            CrmDb db = CrmDb.get();
            CrmDb.Person p = person(r);
            if (p != null && p.has(CrmDb.F_BLOCKED)) {
                done(r, SKIP, "on your block list", 0, null);
                return;
            }
            long last = db.scalar("SELECT IFNULL(MAX(sent),0) FROM outbox WHERE acc=? AND uid=? AND kind=" + CrmDb.K_WELCOME + " AND status=" + CrmDb.S_SENT,
                    CrmDb.args(r.acc, r.uid));
            String text = p == null ? "" : RichText.parse(NameFill.fill(CrmPrefs.welcomeRich(), p.first, p.name, "")).text;
            int d = WelcomeRule.decide(page, whole, last, db.ourSends(r.acc, r.uid), text);
            CrmSender.log("welcome: decision " + d + " uid=" + r.uid);
            if (WelcomeRule.due(d)) {
                set(r, SEND, System.currentTimeMillis() + 60_000, r.tries, "");
                r.state = SEND;
                prepare(r);
            } else if (d == WelcomeRule.ALREADY && r.state == WAIT) {
                done(r, SENT, "", 0, text); // it had arrived, only the confirmation was lost
            } else {
                done(r, SKIP, d == WelcomeRule.ALREADY ? "already welcomed" : d == WelcomeRule.ANSWERED ? "you answered yourself" : "their message was deleted", 0, null);
            }
        } catch (Throwable e) {
            FileLog.e(e);
            later(r, CHECK, "error", WelcomeRule.wait(r.tries), true);
        }
    }

    /** On IO: the CRM's entry of this person, made when missing. */
    private static CrmDb.Person person(Row r) {
        CrmDb db = CrmDb.get();
        CrmDb.Person p = db.person(r.acc, r.uid);
        if (p == null) {
            TLRPC.User u = MessagesController.getInstance(r.acc).getUser(r.uid);
            if (u == null) {
                u = MessagesStorage.getInstance(r.acc).getUserSync(r.uid);
            }
            if (u != null) {
                String uname = UserObject.getPublicUsername(u);
                db.ensure(r.acc, r.uid, UserObject.getUserName(u), u.first_name == null ? "" : u.first_name, uname == null ? "" : uname);
                p = db.person(r.acc, r.uid);
            }
        }
        return p;
    }

    // ------------------------------------------------------------------ sending

    /** On IO: text and user, then the send on the UI thread. */
    private static void prepare(Row r) {
        long until = CrmPrefs.pausedUntil();
        if (!CrmPrefs.pausedReason().isEmpty() && until > System.currentTimeMillis()) {
            later(r, SEND, "Telegram asked to wait", until - System.currentTimeMillis() + 500, false);
            return; // a spam limit (no end time) stops cold messages; answers to somebody who wrote are still tried
        }
        CrmDb.Person p = person(r);
        if (p == null) {
            later(r, CHECK, "person not loaded", WelcomeRule.wait(r.tries), true);
            return;
        }
        RichText.Doc doc = RichText.parse(NameFill.fill(CrmPrefs.welcomeRich(), p.first, p.name, ""));
        if (doc.text.trim().isEmpty()) {
            done(r, SKIP, "the welcome text is empty", 0, null);
            return;
        }
        TLRPC.User cached = MessagesController.getInstance(r.acc).getUser(r.uid);
        TLRPC.User user = cached != null ? cached : MessagesStorage.getInstance(r.acc).getUserSync(r.uid);
        AndroidUtilities.runOnUIThread(() -> {
            if (user == null) {
                later(r, CHECK, "person not loaded", WelcomeRule.wait(r.tries), true);
                return;
            }
            if (cached == null) {
                MessagesController.getInstance(r.acc).putUser(user, true);
            }
            long wait = lastSendAt + GAP_MS - SystemClock.elapsedRealtime();
            lastSendAt = SystemClock.elapsedRealtime() + Math.max(0, wait);
            if (wait > 0) {
                AndroidUtilities.runOnUIThread(() -> send(r, doc), wait); // many new people at once: one after the other
            } else {
                send(r, doc);
            }
        });
    }

    /** UI thread. */
    private static void send(Row r, RichText.Doc doc) {
        Flight old = flights.get(r.key());
        if (old != null && !old.finished) {
            return;
        }
        if (ConnectionsManager.getInstance(r.acc).getConnectionState() == ConnectionsManager.ConnectionStateWaitingForNetwork) {
            later(r, SEND, "no internet", WelcomeRule.wait(r.tries), true);
            return;
        }
        Flight f = new Flight();
        f.row = r;
        f.text = doc.text;
        flights.put(r.key(), f);
        // written down before the send: after a crash the chat is read again, so nobody gets it twice
        Crm.IO.execute(() -> {
            set(r, WAIT, System.currentTimeMillis() + CONFIRM_MS, r.tries, "");
            plan();
        });
        f.observer = (id, account, args) -> {
            if (id == NotificationCenter.messageReceivedByServer) {
                if (args.length > 3 && args[3] instanceof Long && (Long) args[3] == r.uid && args[0] instanceof Integer && f.message != null
                        && (Integer) args[0] == f.message.getId() || args.length > 3 && args[3] instanceof Long && (Long) args[3] == r.uid
                        && args[2] instanceof TLRPC.Message && doc.text.equals(((TLRPC.Message) args[2]).message)) {
                    finish(f, null, args[1] instanceof Integer ? (Integer) args[1] : 0);
                }
            } else if (id == NotificationCenter.messageSendError && f.message != null && args[0] instanceof Integer
                    && (Integer) args[0] == f.message.getId()) {
                finish(f, f.error == null ? "Telegram refused it" : f.error, 0);
            }
        };
        NotificationCenter.getInstance(r.acc).addObserver(f.observer, NotificationCenter.messageReceivedByServer);
        NotificationCenter.getInstance(r.acc).addObserver(f.observer, NotificationCenter.messageSendError);
        CrmSender.sendAutoNow(r.acc, r.uid, doc);
    }

    /** UI thread, from CrmHooks: the message object Telegram made for our text. */
    static void onOwnMessage(int account, long uid, MessageObject m) {
        Flight f = flights.get(account + ":" + uid);
        if (f != null && !f.finished && f.message == null && f.text.contentEquals(m.messageOwner.message == null ? "" : m.messageOwner.message)) {
            f.message = m;
        }
    }

    /** From AlertsCreator.processError (any thread): why Telegram refused a message to this person. */
    static void onSendError(int account, String error, long uid) {
        AndroidUtilities.runOnUIThread(() -> {
            Flight f = flights.get(account + ":" + uid);
            if (f != null && !f.finished) {
                f.error = error;
            }
        });
    }

    private static void drop(Flight f) {
        f.finished = true;
        flights.remove(f.row.key());
        AndroidUtilities.runOnUIThread(() -> { // not while the notification is being delivered
            NotificationCenter.getInstance(f.row.acc).removeObserver(f.observer, NotificationCenter.messageReceivedByServer);
            NotificationCenter.getInstance(f.row.acc).removeObserver(f.observer, NotificationCenter.messageSendError);
        });
    }

    /** UI thread. error null = Telegram has the message. */
    private static void finish(Flight f, String error, int msgId) {
        if (f.finished) {
            return;
        }
        Row r = f.row;
        drop(f);
        if (error == null) {
            done(r, SENT, "", msgId, f.text);
            return;
        }
        if (CrmSender.isPersonGone(error)) {
            done(r, SKIP, CrmSender.explain(error), 0, f.text);
            return;
        }
        // the failed copy (red mark) goes away: the next try makes a new one
        ArrayList<Integer> ids = new ArrayList<>();
        ids.add(f.message.getId());
        MessagesController.getInstance(r.acc).deleteMessages(ids, null, null, r.uid, 0, false, 0);
        int secs = Retry.floodSeconds(error);
        later(r, SEND, error, secs > 0 ? secs * 1000L + 1000 : "PEER_FLOOD".equals(error) ? 1_800_000L : WelcomeRule.wait(r.tries), true);
    }

    // ------------------------------------------------------------------ for the screen

    public static final class Entry {
        public int acc, state;
        public long uid, ts, doneTs, nextAt;
        public String name = "", why = "";
    }

    /** On IO: newest first. */
    public static List<Entry> recent(int limit) {
        List<Entry> out = new ArrayList<>();
        try (Cursor c = CrmDb.get().getReadableDatabase().rawQuery("SELECT w.acc, w.uid, w.state, w.trig_ts, w.done_ts, w.next_at, IFNULL(w.why,''), IFNULL(p.name,'')"
                + " FROM welcome w LEFT JOIN person p ON p.acc=w.acc AND p.uid=w.uid ORDER BY w.trig_ts DESC LIMIT " + limit, null)) {
            while (c.moveToNext()) {
                Entry e = new Entry();
                e.acc = c.getInt(0);
                e.uid = c.getLong(1);
                e.state = c.getInt(2);
                e.ts = c.getLong(3);
                e.doneTs = c.getLong(4);
                e.nextAt = c.getLong(5);
                e.why = c.getString(6);
                e.name = c.getString(7);
                out.add(e);
            }
        }
        return out;
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;

import com.conuse.channels.Tg;
import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.LeadScore;
import com.conuse.crm.core.Signals;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * The one-time scan of existing DM chats. Runs ONLY while Conuse is open and in front (each step
 * checks; going to the background stops it and the next open continues where it stopped).
 * Step 1: the chat list, 100 chats per request (everyone appears with the last message date).
 * Step 2: a few details per chat (message count, price/payment questions, refusals, first date),
 * one small request each with a gap. Nothing is scanned twice; afterwards only new messages count.
 */
public final class CrmScan {

    private static final long GAP_MS = 150;

    public interface Listener {
        void onScanProgress();
    }

    private static boolean running;
    private static int runningAccount = -1;
    private static String status = "";

    private CrmScan() {
    }

    public static boolean isRunning() {
        return running;
    }

    public static String status() {
        return status;
    }

    private static SharedPreferences p() {
        return CrmPrefs.p();
    }

    private static String key(int account, String what) {
        return "scan_" + UserConfig.getInstance(account).getClientUserId() + "_" + what;
    }

    /** "list" → "details" → "done". */
    public static String phase(int account) {
        return p().getString(key(account, "phase"), "list");
    }

    public static boolean allDone() {
        for (int a : Crm.trackedSlots()) {
            if (!"done".equals(phase(a))) {
                return false;
            }
        }
        return true;
    }

    private static boolean foreground() {
        return !ApplicationLoader.mainInterfacePaused && !ApplicationLoader.mainInterfaceStopped;
    }

    /** UI thread. Starts or continues the scan of every ticked account (one after another). */
    public static void resume() {
        if (running || !CrmPrefs.enabled() || !foreground()) {
            return;
        }
        for (int a : Crm.trackedSlots()) {
            if (!"done".equals(phase(a))) {
                running = true;
                runningAccount = a;
                step(a);
                return;
            }
        }
    }

    private static void stop(String why) {
        running = false;
        runningAccount = -1;
        status = why;
        CrmUi.changed();
    }

    private static void step(int account) {
        if (!foreground() || !CrmPrefs.enabled()) {
            stop("Paused — continues when you open the CRM again");
            return;
        }
        String ph = phase(account);
        if ("list".equals(ph)) {
            listPage(account);
        } else if ("details".equals(ph)) {
            detailsBatch(account);
        } else {
            running = false;
            runningAccount = -1;
            status = "";
            resume(); // next account
        }
    }

    // ------------------------------------------------------------------ step 1: chat list

    private static void listPage(int account) {
        int folder = p().getInt(key(account, "folder"), 0);
        TLRPC.TL_messages_getDialogs req = new TLRPC.TL_messages_getDialogs();
        req.limit = 100;
        req.folder_id = folder;
        req.flags |= 2;
        req.offset_date = p().getInt(key(account, "odate"), 0);
        req.offset_id = p().getInt(key(account, "oid"), 0);
        long opeer = p().getLong(key(account, "opeer"), 0);
        req.offset_peer = opeer == 0 ? new TLRPC.TL_inputPeerEmpty() : MessagesController.getInstance(account).getInputPeer(opeer);
        if (req.offset_peer == null) {
            req.offset_peer = new TLRPC.TL_inputPeerEmpty();
        }
        Tg.read(account, req, (response, error) -> {
            if (error != null || !(response instanceof TLRPC.messages_Dialogs)) {
                stop(error == null ? "Scan stopped" : "Scan stopped: " + error.text);
                return;
            }
            TLRPC.messages_Dialogs res = (TLRPC.messages_Dialogs) response;
            MessagesController.getInstance(account).putUsers(res.users, false);
            long self = UserConfig.getInstance(account).getClientUserId();
            HashMap<Long, TLRPC.User> users = new HashMap<>();
            for (TLRPC.User u : res.users) {
                users.put(u.id, u);
            }
            HashMap<Long, TLRPC.Message> tops = new HashMap<>();
            for (TLRPC.Message m : res.messages) {
                if (m.peer_id != null && m.peer_id.user_id != 0) {
                    tops.put(m.peer_id.user_id, m);
                }
            }
            List<Object[]> rows = new ArrayList<>();
            TLRPC.Message lastMsg = null;
            long lastPeer = 0;
            for (TLRPC.Dialog d : res.dialogs) {
                long uid = d.peer == null ? 0 : d.peer.user_id;
                TLRPC.Message top = null;
                for (TLRPC.Message m : res.messages) {
                    if (m.id == d.top_message && m.peer_id != null && sameDialog(m.peer_id, d.peer)) {
                        top = m;
                        break;
                    }
                }
                if (top != null) {
                    lastMsg = top;
                    lastPeer = dialogIdOf(d.peer);
                }
                if (uid == 0 || uid == self) {
                    continue;
                }
                TLRPC.User u = users.get(uid);
                if (u == null || u.bot || u.self || u.support || UserObject.isDeleted(u) || UserObject.isService(uid) || UserObject.isReplyUser(uid)) {
                    continue;
                }
                if (top == null) {
                    top = tops.get(uid);
                }
                String uname = UserObject.getPublicUsername(u);
                rows.add(new Object[]{uid, UserObject.getUserName(u), u.first_name == null ? "" : u.first_name, uname == null ? "" : uname, top});
            }
            boolean end = res.dialogs.size() < req.limit || res instanceof TLRPC.TL_messages_dialogs || lastMsg == null;
            final TLRPC.Message fLast = lastMsg;
            final long fPeer = lastPeer;
            Crm.IO.execute(() -> {
                saveListRows(account, rows);
                SharedPreferences.Editor e = p().edit();
                e.putInt(key(account, "found"), p().getInt(key(account, "found"), 0) + rows.size());
                if (end) {
                    if (folder == 0) {
                        e.putInt(key(account, "folder"), 1); // then the archive
                    } else {
                        e.putString(key(account, "phase"), "details");
                    }
                    e.remove(key(account, "odate")).remove(key(account, "oid")).remove(key(account, "opeer"));
                } else {
                    e.putInt(key(account, "odate"), fLast.date);
                    e.putInt(key(account, "oid"), fLast.id);
                    e.putLong(key(account, "opeer"), fPeer);
                }
                e.apply();
                status = "Reading your chat list… " + p().getInt(key(account, "found"), 0) + " people";
                CrmUi.changed();
                AndroidUtilities.runOnUIThread(() -> step(account), GAP_MS);
            });
        });
    }

    private static boolean sameDialog(TLRPC.Peer a, TLRPC.Peer b) {
        return a.user_id == b.user_id && a.chat_id == b.chat_id && a.channel_id == b.channel_id;
    }

    private static long dialogIdOf(TLRPC.Peer p) {
        if (p.user_id != 0) {
            return p.user_id;
        }
        if (p.chat_id != 0) {
            return -p.chat_id;
        }
        return -p.channel_id;
    }

    private static void saveListRows(int account, List<Object[]> rows) {
        CrmDb db = CrmDb.get();
        db.getWritableDatabase().beginTransaction();
        try {
            for (Object[] r : rows) {
                long uid = (Long) r[0];
                db.ensure(account, uid, (String) r[1], (String) r[2], (String) r[3]);
                CrmDb.Person p = db.person(account, uid);
                if (p == null) {
                    continue;
                }
                ContentValues v = new ContentValues();
                TLRPC.Message top = (TLRPC.Message) r[4];
                if (top != null) {
                    long ts = top.date * 1000L;
                    if (ts > p.lastTs) {
                        v.put("last_ts", ts);
                        v.put("last_dir", top.out ? 2 : 1);
                        String t = top.message == null ? "" : top.message;
                        if (t.isEmpty() && top.media != null && !(top.media instanceof TLRPC.TL_messageMediaEmpty)) {
                            t = "📎 Attachment";
                        }
                        v.put("last_text", t.length() > 300 ? t.substring(0, 300) : t);
                        if (top.out) {
                            v.put("last_out", Math.max(ts, p.lastOut));
                        } else {
                            v.put("last_in", Math.max(ts, p.lastIn));
                        }
                    }
                }
                v.put("flags", p.flags | CrmDb.F_OLD);
                db.update(account, uid, v);
                if (!p.has(CrmDb.F_OLD)) {
                    db.setTag(account, uid, CrmDb.TAG_OLD, true, false);
                }
            }
            db.getWritableDatabase().setTransactionSuccessful();
        } finally {
            db.getWritableDatabase().endTransaction();
        }
    }

    // ------------------------------------------------------------------ step 2: details

    private static void detailsBatch(int account) {
        Crm.IO.execute(() -> {
            CrmDb db = CrmDb.get();
            List<Long> batch = new ArrayList<>();
            try (Cursor c = db.getReadableDatabase().rawQuery("SELECT uid FROM person WHERE acc=? AND (flags & " + CrmDb.F_SCANNED
                    + ")=0 AND (flags & " + CrmDb.F_OLD + ")!=0 ORDER BY last_ts DESC LIMIT 10", CrmDb.args(account))) {
                while (c.moveToNext()) {
                    batch.add(c.getLong(0));
                }
            }
            int left = (int) db.scalar("SELECT COUNT(*) FROM person WHERE acc=? AND (flags & " + CrmDb.F_SCANNED + ")=0 AND (flags & " + CrmDb.F_OLD + ")!=0",
                    CrmDb.args(account));
            int all = (int) db.scalar("SELECT COUNT(*) FROM person WHERE acc=? AND (flags & " + CrmDb.F_OLD + ")!=0", CrmDb.args(account));
            if (batch.isEmpty()) {
                p().edit().putString(key(account, "phase"), "done").putLong(key(account, "done_at"), System.currentTimeMillis()).apply();
                AndroidUtilities.runOnUIThread(() -> step(account));
                return;
            }
            status = "Reading chat details… " + (all - left) + " / " + all;
            CrmUi.changed();
            // after an app restart the users may only be in Telegram's local database
            List<TLRPC.User> load = new ArrayList<>();
            for (long uid : batch) {
                if (MessagesController.getInstance(account).getUser(uid) == null) {
                    TLRPC.User u = org.telegram.messenger.MessagesStorage.getInstance(account).getUserSync(uid);
                    if (u != null) {
                        load.add(u);
                    }
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                for (TLRPC.User u : load) {
                    MessagesController.getInstance(account).putUser(u, true);
                }
                detailOne(account, batch, 0);
            });
        });
    }

    private static void detailOne(int account, List<Long> batch, int i) {
        if (i >= batch.size()) {
            step(account);
            return;
        }
        if (!foreground()) {
            stop("Paused — continues when you open the CRM again");
            return;
        }
        long uid = batch.get(i);
        TLRPC.InputPeer peer = MessagesController.getInstance(account).getInputPeer(uid);
        if (peer == null || peer instanceof TLRPC.TL_inputPeerEmpty) {
            Crm.IO.execute(() -> CrmDb.get().setFlag(account, uid, CrmDb.F_SCANNED, true));
            AndroidUtilities.runOnUIThread(() -> detailOne(account, batch, i + 1), 50);
            return;
        }
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = peer;
        req.limit = 30;
        Tg.read(account, req, (response, error) -> {
            if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT")) {
                stop("Telegram asked to slow down — continues later");
                return;
            }
            if (!(response instanceof TLRPC.messages_Messages)) {
                Crm.IO.execute(() -> CrmDb.get().setFlag(account, uid, CrmDb.F_SCANNED, true));
                AndroidUtilities.runOnUIThread(() -> detailOne(account, batch, i + 1), GAP_MS);
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            int total = res instanceof TLRPC.TL_messages_messagesSlice || res instanceof TLRPC.TL_messages_channelMessages ? res.count : res.messages.size();
            List<TLRPC.Message> sample = new ArrayList<>(res.messages);
            if (total > sample.size()) {
                // long chat: one more small request for the very first message (first conversation date)
                TLRPC.TL_messages_getHistory first = new TLRPC.TL_messages_getHistory();
                first.peer = peer;
                first.offset_id = 1;
                first.add_offset = -1;
                first.limit = 1;
                AndroidUtilities.runOnUIThread(() -> Tg.read(account, first, (r2, e2) -> {
                    long firstTs = 0;
                    if (r2 instanceof TLRPC.messages_Messages && !((TLRPC.messages_Messages) r2).messages.isEmpty()) {
                        firstTs = ((TLRPC.messages_Messages) r2).messages.get(0).date * 1000L;
                    }
                    saveDetails(account, uid, total, sample, firstTs);
                    AndroidUtilities.runOnUIThread(() -> detailOne(account, batch, i + 1), GAP_MS);
                }), GAP_MS);
            } else {
                long firstTs = sample.isEmpty() ? 0 : sample.get(sample.size() - 1).date * 1000L;
                saveDetails(account, uid, total, sample, firstTs);
                AndroidUtilities.runOnUIThread(() -> detailOne(account, batch, i + 1), GAP_MS);
            }
        });
    }

    private static void saveDetails(int account, long uid, int total, List<TLRPC.Message> sample, long firstTs) {
        Crm.IO.execute(() -> {
            CrmDb db = CrmDb.get();
            CrmDb.Person p = db.person(account, uid);
            if (p == null) {
                return;
            }
            long now = System.currentTimeMillis();
            int ins = 0, price = 0, pay = 0;
            int flags = p.flags | CrmDb.F_SCANNED;
            long lastIn = p.lastIn, lastOut = p.lastOut;
            String ref = "";
            for (TLRPC.Message m : sample) {
                long ts = m.date * 1000L;
                String t = m.message == null ? "" : m.message;
                if (m.out) {
                    lastOut = Math.max(lastOut, ts);
                    continue;
                }
                ins++;
                lastIn = Math.max(lastIn, ts);
                Signals.Result s = Signals.scan(t, false);
                if (s.has(Signals.PRICE)) {
                    price++;
                }
                if (s.has(Signals.PAYMENT)) {
                    pay++;
                }
                if (s.has(Signals.REFUSAL)) {
                    flags |= CrmDb.F_REFUSED;
                }
                if (s.has(Signals.COMPLAINT) && now - ts < 14 * CrmTime.DAY) {
                    flags |= CrmDb.F_COMPLAINT;
                }
                if (s.has(Signals.REFERRAL)) {
                    ref = s.referrer; // oldest in the sample wins (list is newest first)
                }
            }
            int estIns = sample.isEmpty() ? 0 : Math.round(total * (ins / (float) sample.size()));
            ContentValues v = new ContentValues();
            v.put("msgs", Math.max(p.msgs, total));
            v.put("ins", Math.max(p.ins, estIns));
            v.put("price_n", Math.max(p.priceN, price));
            v.put("pay_n", Math.max(p.payN, pay));
            v.put("last_in", lastIn);
            v.put("last_out", lastOut);
            if (firstTs > 0 && (p.firstTs == 0 || firstTs < p.firstTs)) {
                v.put("first_ts", firstTs);
            }
            if (!ref.isEmpty() && p.refName.isEmpty()) {
                v.put("ref_name", ref);
            }
            v.put("flags", flags);
            int days = lastIn > 0 ? CrmTime.daysBetween(lastIn, now, null) : -1;
            v.put("score", LeadScore.score(Math.max(p.ins, estIns), price, pay, days, (flags & CrmDb.F_PAYPENDING) != 0,
                    (flags & CrmDb.F_PURCHASED) != 0, (flags & CrmDb.F_REFUSED) != 0, (flags & CrmDb.F_BLOCKED) != 0));
            db.update(account, uid, v);
        });
    }

    /** For the panel: how far the scan is. */
    public static String progress() {
        if (running) {
            return status;
        }
        if (!allDone()) {
            return status.isEmpty() ? "First scan not finished — it continues while the CRM is open" : status;
        }
        return "";
    }

    /** Debug: scan again from scratch for this account (keeps tags/notes). */
    public static void reset(int account) {
        p().edit().remove(key(account, "phase")).remove(key(account, "folder")).remove(key(account, "found"))
                .remove(key(account, "odate")).remove(key(account, "oid")).remove(key(account, "opeer")).apply();
        Crm.IO.execute(() -> CrmDb.get().getWritableDatabase().execSQL("UPDATE person SET flags = flags & ~" + CrmDb.F_SCANNED + " WHERE acc=?",
                new Object[]{account}));
    }
}

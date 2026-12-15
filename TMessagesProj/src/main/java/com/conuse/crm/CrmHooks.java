/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;

import com.conuse.ai.AiSettings;
import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.LeadScore;
import com.conuse.crm.core.NameFill;
import com.conuse.crm.core.Signals;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Where the CRM learns about messages. Called from the AI module's hooks (no extra upstream
 * hooks, no extra background work): every incoming and outgoing private message of a ticked
 * account updates that person's row on the CRM thread.
 */
public final class CrmHooks {

    /** Owner's text that names a price ("₹999", "Rs 1500", "999 rupees", "1,499/-", "৳"). */
    private static final Pattern PRICE_IN_TEXT = Pattern.compile("(₹|rs\\.?|inr|৳|tk\\.?|rupees?|taka|টাকা|रुपये|/-)\\s*\\d|\\d[\\d,.]*\\s*(₹|rs\\.?|inr|৳|tk|rupees?|taka|টাকা|रुपये|/-)",
            Pattern.CASE_INSENSITIVE);

    private static final Map<String, Boolean> seen = new LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > 500;
        }
    };

    private CrmHooks() {
    }

    private static synchronized boolean firstTime(String key) {
        return seen.put(key, Boolean.TRUE) == null;
    }

    /** The AI auto-reply will answer this chat (so the CRM's welcome / busy reply stay quiet). */
    public static boolean aiAnswers(int account, long uid) {
        try {
            return AiSettings.isMasterOn() && AiSettings.isChatEnabled(account, uid) && !AiSettings.isBlocked(account, uid)
                    && !AiSettings.isPaused(account, uid, System.currentTimeMillis());
        } catch (Throwable t) {
            return false;
        }
    }

    private static String text(MessageObject m) {
        String t = m.messageOwner.message;
        if (t == null || t.isEmpty()) {
            if (m.isVoice()) {
                return "🎤 Voice message";
            }
            if (m.isPhoto()) {
                return "🖼 Photo";
            }
            if (m.isVideo() || m.isRoundVideo()) {
                return "📹 Video";
            }
            if (m.messageOwner.media != null) {
                return "📎 Attachment";
            }
            return "";
        }
        return t.length() > 300 ? t.substring(0, 300) : t;
    }

    /** UI thread, from AiHooks.onNewMessages (DMs with real users only, already de-duplicated). */
    public static void onIncoming(int account, TLRPC.User user, MessageObject m) {
        if (!Crm.isTracked(account) || user == null || m == null || m.messageOwner == null) {
            return;
        }
        final long uid = user.id;
        final String name = UserObject.getUserName(user);
        final String first = user.first_name == null ? "" : user.first_name;
        final String uname = UserObject.getPublicUsername(user) == null ? "" : UserObject.getPublicUsername(user);
        final long ts = m.messageOwner.date * 1000L;
        final String text = text(m);
        Crm.IO.execute(() -> {
            try {
                handleIncoming(account, uid, name, first, uname, ts, text);
            } catch (Throwable ignore) {
            }
        });
    }

    private static void handleIncoming(int account, long uid, String name, String first, String uname, long ts, String text) {
        CrmDb db = CrmDb.get();
        db.ensure(account, uid, name, first, uname);
        CrmDb.Person p = db.person(account, uid);
        if (p == null) {
            return;
        }
        Signals.Result sig = Signals.scan(text, false);
        ContentValues v = new ContentValues();
        boolean newer = ts >= p.lastTs;
        if (newer) {
            v.put("last_ts", ts);
            v.put("last_dir", 1);
            v.put("last_text", text);
        }
        v.put("last_in", Math.max(ts, p.lastIn));
        if (p.firstTs == 0 || ts < p.firstTs) {
            v.put("first_ts", ts);
        }
        v.put("msgs", p.msgs + 1);
        v.put("ins", p.ins + 1);
        int flags = p.flags;
        int priceN = p.priceN + (sig.has(Signals.PRICE) ? 1 : 0);
        int payN = p.payN + (sig.has(Signals.PAYMENT) ? 1 : 0);
        v.put("price_n", priceN);
        v.put("pay_n", payN);
        if (sig.has(Signals.REFUSAL)) {
            flags |= CrmDb.F_REFUSED; // nothing automatic any more; the owner decides
        }
        if (sig.has(Signals.COMPLAINT)) {
            flags |= CrmDb.F_COMPLAINT;
        }
        if (sig.has(Signals.REFERRAL) && p.refName.isEmpty() && p.ins <= 5) {
            v.put("ref_name", sig.referrer);
            long refUid = CrmData.findByName(account, sig.referrer, uid);
            if (refUid != 0) {
                v.put("ref_uid", refUid);
            }
        }
        if (sig.has(Signals.PROMISE)) {
            db.addPromise(account, uid, sig.promiseText, CrmTime.dayKey(CrmTime.addDays(ts, sig.promiseDays, null)), false, ts);
        }
        // a reply ends the reminder cycle; the owner's next message starts a new one
        if (p.remAnchor > 0 || p.remStage > 0) {
            v.put("rem_anchor", 0);
            v.put("rem_stage", 0);
            v.put("ai_text", "");
            v.put("ai_stage", -1);
            db.markReplied(account, uid);
        }
        v.put("flags", flags);
        int days = CrmTime.daysBetween(ts, System.currentTimeMillis(), null);
        v.put("score", LeadScore.score(p.ins + 1, priceN, payN, Math.max(0, days), (flags & CrmDb.F_PAYPENDING) != 0,
                (flags & CrmDb.F_PURCHASED) != 0, (flags & CrmDb.F_REFUSED) != 0, (flags & CrmDb.F_BLOCKED) != 0));
        db.update(account, uid, v);
        CrmSender.reschedule();
        // busy-hours auto reply (default OFF), never when the AI auto-reply answers this chat
        if (CrmPrefs.busyOn() && (flags & (CrmDb.F_BLOCKED | CrmDb.F_REFUSED)) == 0
                && System.currentTimeMillis() - ts < 10 * CrmTime.MIN
                && CrmTime.inWindow(System.currentTimeMillis(), CrmPrefs.busyStart(), CrmPrefs.busyEnd(), null)
                && System.currentTimeMillis() - p.busyTs > 8 * CrmTime.HOUR) {
            ContentValues b = new ContentValues();
            b.put("busy_ts", System.currentTimeMillis());
            db.update(account, uid, b);
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                if (!aiAnswers(account, uid)) {
                    CrmSender.sendAuto(account, uid, CrmDb.K_BUSY, NameFill.fill(CrmPrefs.busyRich(), first, name, ""));
                }
            }, 6000); // after a possible welcome
        }
        CrmUi.changed();
    }

    /** UI thread, from AiHooks.onDialogMessages: the owner (or the AI, or the CRM) sent something. */
    public static void onOutgoing(int account, long dialogId, MessageObject m) {
        if (!Crm.isTracked(account) || m == null || m.messageOwner == null || dialogId <= 0) {
            return;
        }
        if (!firstTime(account + ":" + dialogId + ":" + m.getId())) {
            return;
        }
        TLRPC.User user = MessagesController.getInstance(account).getUser(dialogId);
        if (user == null || user.bot || user.self || UserObject.isDeleted(user)) {
            return;
        }
        final String name = UserObject.getUserName(user);
        final String first = user.first_name == null ? "" : user.first_name;
        final String uname = UserObject.getPublicUsername(user) == null ? "" : UserObject.getPublicUsername(user);
        final long ts = m.messageOwner.date > 0 ? m.messageOwner.date * 1000L : System.currentTimeMillis();
        final String text = text(m);
        final boolean byCrm = CrmSender.isCrmSend(account, dialogId);
        Crm.IO.execute(() -> {
            try {
                handleOutgoing(account, dialogId, name, first, uname, ts, text, byCrm);
            } catch (Throwable ignore) {
            }
        });
    }

    private static void handleOutgoing(int account, long uid, String name, String first, String uname, long ts, String text, boolean byCrm) {
        CrmDb db = CrmDb.get();
        db.ensure(account, uid, name, first, uname);
        CrmDb.Person p = db.person(account, uid);
        if (p == null) {
            return;
        }
        ContentValues v = new ContentValues();
        if (ts >= p.lastTs) {
            v.put("last_ts", ts);
            v.put("last_dir", 2);
            v.put("last_text", text);
        }
        v.put("last_out", Math.max(ts, p.lastOut));
        if (p.firstTs == 0 || ts < p.firstTs) {
            v.put("first_ts", ts);
        }
        v.put("msgs", p.msgs + 1);
        int flags = p.flags & ~CrmDb.F_PENDING; // replied: the "needs my reply" marker goes away
        if (!byCrm) {
            // a new reminder cycle starts from the owner's own message (AI replies count as the owner's)
            long start = CrmPrefs.remindersStart();
            if (CrmPrefs.remindersOn() && start > 0 && ts >= start) {
                v.put("rem_anchor", ts);
                v.put("rem_stage", 0);
                v.put("ai_text", "");
                v.put("ai_stage", -1);
            }
            if (p.priceN > 0 && PRICE_IN_TEXT.matcher(text).find() && (flags & CrmDb.F_PURCHASED) == 0) {
                flags |= CrmDb.F_PAYPENDING;
            }
            Signals.Result sig = Signals.scan(text, true);
            if (sig.has(Signals.PROMISE)) {
                db.addPromise(account, uid, sig.promiseText, CrmTime.dayKey(CrmTime.addDays(ts, sig.promiseDays, null)), true, ts);
            }
        }
        v.put("flags", flags);
        db.update(account, uid, v);
        CrmSender.reschedule();
        CrmUi.changed();
    }

    /** From NewUsers: the server confirmed this is the person's very first message to the owner. */
    public static void onFirstTime(int account, long uid) {
        if (!Crm.isTracked(account)) {
            return;
        }
        TLRPC.User user = MessagesController.getInstance(account).getUser(uid);
        if (user == null) {
            return;
        }
        final String name = UserObject.getUserName(user);
        final String first = user.first_name == null ? "" : user.first_name;
        final String uname = UserObject.getPublicUsername(user) == null ? "" : UserObject.getPublicUsername(user);
        final boolean sendWelcome = CrmPrefs.welcomeOn() && !aiAnswers(account, uid);
        Crm.IO.execute(() -> {
            CrmDb db = CrmDb.get();
            db.ensure(account, uid, name, first, uname);
            db.setTag(account, uid, CrmDb.TAG_NEW, true, false);
            CrmDb.Person p = db.person(account, uid);
            if (p != null && sendWelcome && !p.has(CrmDb.F_BLOCKED)) {
                String text = NameFill.fill(CrmPrefs.welcomeRich(), first, name, "");
                org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> CrmSender.sendAuto(account, uid, CrmDb.K_WELCOME, text), 2500);
            }
            CrmUi.changed();
        });
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.FreshCheck;
import com.conuse.crm.core.NameFill;
import com.conuse.crm.core.Pacing;
import com.conuse.crm.core.Retry;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends reminders and bulk messages, one at a time, at an exact alarm: the phone wakes, the app
 * checks the person has not replied meanwhile, sends one message, sets the next alarm and goes
 * back to sleep. No service, no polling, no loop. Inside the window (default 9-21), under the
 * daily limit, with the minimum gap. A flood wait or spam limit from Telegram stops all sending
 * until the owner resumes it in the panel.
 */
public final class CrmSender {

    public static final String ACTION = "com.conuse.crm.SEND";
    private static final int REQ = 0xC4A1;
    private static final long CRM_WINDOW_MS = 20_000;
    private static final long CONFIRM_TIMEOUT_MS = 45_000;

    private static final ConcurrentHashMap<String, Long> crmWindow = new ConcurrentHashMap<>();
    /** Text of the last automatic message per chat: it is not an answer by the owner. */
    private static final ConcurrentHashMap<String, String> autoText = new ConcurrentHashMap<>();
    private static final Random random = new Random();

    /** The send in progress (UI thread only). */
    private static Pending pending;

    private static final class Pending {
        int account;
        long uid;
        int kind;
        int stage;
        long outId;
        boolean ai;
        String text;
        long startedAt;
        int msgId;
        Runnable done;
        NotificationCenter.NotificationCenterDelegate observer;
        boolean finished;
    }

    private CrmSender() {
    }

    // ------------------------------------------------------------------ "was this message ours?"

    public static boolean isCrmSend(int account, long dialogId) {
        Long until = crmWindow.get(account + ":" + dialogId);
        return until != null && until > SystemClock.elapsedRealtime();
    }

    private static void markCrmSend(int account, long dialogId) {
        crmWindow.put(account + ":" + dialogId, SystemClock.elapsedRealtime() + CRM_WINDOW_MS);
    }

    /** Whether this outgoing message is one Conuse sent by itself (welcome, busy reply, reminder, bulk). */
    static boolean isAutoSend(int account, long dialogId, String text) {
        String t = autoText.get(account + ":" + dialogId);
        return t != null && isCrmSend(account, dialogId) && t.trim().equals(text == null ? "" : text.trim());
    }

    /** Test builds only: writes the sender's steps to logcat (tag ConuseCrm); no names or texts. */
    static void log(String s) {
        if (BuildVars.DEBUG_VERSION) {
            android.util.Log.i("ConuseCrm", s);
        }
    }

    /** Test builds: the fake customers (dry-run test) never reach Telegram. */
    private static boolean isFake(int account) {
        return account == CrmTestData.FAKE_ACC;
    }

    /** Test builds: "dry run" switch, fake customers go through the real sender, nothing reaches Telegram. */
    static boolean testDry() {
        return BuildVars.DEBUG_VERSION && CrmPrefs.p().getBoolean("test_dry", false);
    }

    /** UI thread. Sends through Telegram's normal path, so the message shows in the chat at once. */
    private static void sendText(int account, long uid, String text) {
        if (isFake(account)) {
            log("dry send uid=" + uid);
            return;
        }
        markCrmSend(account, uid);
        try {
            com.conuse.ai.TelegramBridge.markExternalSend(account, uid); // the AI must not think the owner took over
        } catch (Throwable ignore) {
        }
        SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(text, uid));
    }

    /**
     * Welcome / busy reply: an answer to the person's own message, so no window, gap or daily limit.
     * {@code markup} = the filled-in text with its formatting ({@link com.conuse.crm.core.RichText}).
     */
    public static void sendAuto(int account, long uid, int kind, String markup) {
        com.conuse.crm.core.RichText.Doc doc = com.conuse.crm.core.RichText.parse(markup);
        final String text = doc.text;
        if (text.trim().isEmpty() || !Crm.isTracked(account)) {
            return;
        }
        if (!CrmPrefs.pausedReason().isEmpty()) {
            return; // Telegram limited us: not even auto replies
        }
        if (isFake(account)) {
            log("dry send uid=" + uid);
        } else {
            markCrmSend(account, uid);
            try {
                com.conuse.ai.TelegramBridge.markExternalSend(account, uid); // the AI must not think the owner took over
            } catch (Throwable ignore) {
            }
            autoText.put(account + ":" + uid, text);
            RichTg.send(account, uid, doc);
        }
        Crm.IO.execute(() -> {
            CrmDb.Out o = new CrmDb.Out();
            o.acc = account;
            o.uid = uid;
            o.kind = kind;
            o.text = text;
            o.status = CrmDb.S_SENT;
            o.sent = System.currentTimeMillis();
            o.due = o.sent;
            CrmDb.get().addOut(o);
            CrmUi.changed();
        });
    }

    /** UI thread, from {@link Welcome}: hands the text to Telegram; Welcome itself waits for the confirmation. */
    static void sendAutoNow(int account, long uid, com.conuse.crm.core.RichText.Doc doc) {
        markCrmSend(account, uid);
        try {
            com.conuse.ai.TelegramBridge.markExternalSend(account, uid);
        } catch (Throwable ignore) {
        }
        autoText.put(account + ":" + uid, doc.text);
        RichTg.send(account, uid, doc);
    }

    /** Errors that no later try can mend. */
    static boolean isPersonGone(String error) {
        return error != null && (error.equals("USER_IS_BLOCKED") || error.equals("INPUT_USER_DEACTIVATED")
                || error.startsWith("PRIVACY") || error.startsWith("ALLOW_PAYMENT_REQUIRED") || error.equals("PEER_ID_INVALID")
                || error.equals("YOU_BLOCKED_USER"));
    }

    static String explain(String error) {
        if (error == null) {
            return "";
        }
        if (error.equals("USER_IS_BLOCKED")) {
            return "they blocked you";
        }
        if (error.equals("YOU_BLOCKED_USER")) {
            return "you blocked them in Telegram";
        }
        if (error.equals("INPUT_USER_DEACTIVATED")) {
            return "their account is deleted";
        }
        if (error.startsWith("PRIVACY") || error.startsWith("ALLOW_PAYMENT_REQUIRED")) {
            return "their privacy settings don't allow it";
        }
        return error;
    }

    /** Owner pressed a quick reply / sent from the CRM by hand. */
    public static void sendNow(int account, long uid, String text) {
        autoText.remove(account + ":" + uid); // an answer by the owner
        sendText(account, uid, text);
    }

    // ------------------------------------------------------------------ what is next

    /** Next item to send: a due reminder or a queued bulk message. */
    static final class Next {
        int kind;
        int account;
        long uid;
        int stage;
        long due;
        long outId;
        String text;
    }

    private static int[] slots() {
        int[] t = Crm.trackedSlots();
        if (!testDry()) {
            return t;
        }
        int[] r = java.util.Arrays.copyOf(t, t.length + 1);
        r[t.length] = CrmTestData.FAKE_ACC;
        return r;
    }

    private static String inSlots(int[] s) {
        StringBuilder b = new StringBuilder("(");
        for (int i = 0; i < s.length; i++) {
            b.append(i == 0 ? "" : ",").append(s[i]);
        }
        return b.append(")").toString();
    }

    /** Called on {@link Crm#IO}. */
    static Next findNext() {
        int[] s = slots();
        if (s.length == 0) {
            return null;
        }
        CrmDb db = CrmDb.get();
        Next best = null;
        if (CrmPrefs.remindersOn()) {
            int[] o = CrmPrefs.reminderOffsets();
            long unit = CrmPrefs.reminderUnitMs();
            StringBuilder due = new StringBuilder("rem_anchor + CASE rem_stage");
            for (int i = 0; i < o.length; i++) {
                due.append(" WHEN ").append(i).append(" THEN ").append(o[i] * unit);
            }
            due.append(" END");
            int mask = CrmDb.F_EXCLUDED | CrmDb.F_BLOCKED | CrmDb.F_REFUSED | CrmDb.F_PURCHASED;
            // a person whose last check failed waits (retry_at), so the people behind them go first
            String sql = "SELECT acc, uid, rem_stage, MAX(" + due + ", retry_at) AS due FROM person WHERE rem_anchor > 0 AND rem_stage < " + o.length
                    + " AND last_dir = 2 AND (flags & " + mask + ") = 0 AND acc IN " + inSlots(s) + " ORDER BY due LIMIT 1";
            try (Cursor c = db.getReadableDatabase().rawQuery(sql, null)) {
                if (c.moveToFirst()) {
                    best = new Next();
                    best.kind = CrmDb.K_REMINDER;
                    best.account = c.getInt(0);
                    best.uid = c.getLong(1);
                    best.stage = c.getInt(2);
                    best.due = c.getLong(3);
                }
            }
        }
        String bulk = "SELECT o.id, o.acc, o.uid, o.due, o.text FROM outbox o JOIN camp c ON c.id=o.camp WHERE o.status=" + CrmDb.S_QUEUED
                + " AND o.kind=" + CrmDb.K_BULK + " AND c.status=" + CrmDb.C_ACTIVE + " AND o.acc IN " + inSlots(s) + " ORDER BY o.due, o.id LIMIT 1";
        try (Cursor c = db.getReadableDatabase().rawQuery(bulk, null)) {
            if (c.moveToFirst()) {
                long d = c.getLong(3);
                if (best == null || d < best.due) {
                    best = new Next();
                    best.kind = CrmDb.K_BULK;
                    best.outId = c.getLong(0);
                    best.account = c.getInt(1);
                    best.uid = c.getLong(2);
                    best.due = d;
                    best.text = c.getString(4);
                }
            }
        }
        return best;
    }

    /** When the next send may happen (or -1: nothing to send / CRM off / paused). On {@link Crm#IO}. */
    static long nextTime(Next n, long now) {
        if (n == null || !CrmPrefs.enabled()) {
            return -1;
        }
        long notBefore = 0;
        if (!CrmPrefs.pausedReason().isEmpty()) {
            long until = CrmPrefs.pausedUntil();
            if (until <= 0) {
                return -1; // spam limit: only the owner resumes
            }
            notBefore = until; // flood wait: resumes by itself when it is over
        }
        notBefore = Math.max(notBefore, CrmPrefs.netWaitUntil()); // phone was offline: everyone waits a bit
        CrmDb db = CrmDb.get();
        int sentToday = db.sentSince(CrmTime.startOfDay(now));
        long t = Pacing.nextSendTime(Math.max(now, notBefore), n.due, sentToday, db.lastSentAt(), CrmPrefs.rules(), random.nextDouble(), TimeZone.getDefault());
        return t;
    }

    /** A flood-wait pause whose time is over ends by itself. On {@link Crm#IO}. */
    private static void resumeIfWaitOver(long now) {
        long until = CrmPrefs.pausedUntil();
        if (!CrmPrefs.pausedReason().isEmpty() && until > 0 && now >= until) {
            log("flood wait over, sending resumes");
            CrmPrefs.setPaused("");
            CrmUi.changed();
        }
    }

    // ------------------------------------------------------------------ alarm

    private static PendingIntent intent(Context c) {
        Intent i = new Intent(c, CrmAlarmReceiver.class).setAction(ACTION);
        return PendingIntent.getBroadcast(c, REQ, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static boolean canExact(Context c) {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    /** Works out the next send and sets (or clears) the single alarm. Cheap: one or two queries. */
    public static void reschedule() {
        Crm.IO.execute(() -> {
            try {
                long now = System.currentTimeMillis();
                resumeIfWaitOver(now);
                long t = nextTime(findNext(), now);
                setAlarm(withWelcome(t));
                CrmPrefs.put("next_send", t);
                log("next alarm in " + (t < 0 ? "none" : ((t - now) / 1000) + " s"));
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    /** The one alarm also wakes the phone for a welcome message that has to be tried again. On {@link Crm#IO}. */
    private static long withWelcome(long t) {
        long w = Welcome.nextAt();
        return w < 0 ? t : t < 0 ? w : Math.min(t, w);
    }

    private static void setAlarm(long at) {
        Context c = ApplicationLoader.applicationContext;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        PendingIntent pi = intent(c);
        if (at < 0) {
            am.cancel(pi);
            return;
        }
        at = Math.max(at, System.currentTimeMillis() + 1000);
        if (canExact(c)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); // until "Alarms & reminders" is allowed
        }
    }

    /** Receiver for the alarm (and boot / app update, which clear alarms). */
    public static final class CrmAlarmReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent == null ? null : intent.getAction();
            if (!ACTION.equals(a)) {
                if (CrmPrefs.enabled()) {
                    reschedule(); // boot / update: just set the alarm again
                }
                return;
            }
            PendingResult result = goAsync();
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "conuse:crm-send");
            wl.acquire(70_000);
            Runnable finish = () -> {
                // the phone may sleep only after the queued work (the next alarm) is done
                Crm.IO.execute(() -> Crm.IO.execute(() -> {
                    try {
                        if (wl.isHeld()) {
                            wl.release();
                        }
                    } catch (Throwable ignore) {
                    }
                }));
                try {
                    result.finish();
                } catch (Throwable ignore) {
                }
            };
            try {
                ApplicationLoader.postInitApplication();
            } catch (Throwable ignore) {
            }
            Crm.invalidateAccounts();
            AndroidUtilities.runOnUIThread(() -> runOnce(finish));
        }
    }

    /** UI thread. One send (at most), then the next alarm. */
    static void runOnce(Runnable finish) {
        if (pending != null && !pending.finished && SystemClock.elapsedRealtime() - pending.startedAt < 60_000) {
            finish.run(); // previous send still waiting for Telegram
            return;
        }
        Crm.IO.execute(() -> {
            long now = System.currentTimeMillis();
            log("alarm");
            Welcome.flush();
            Next n = null;
            long t = -1;
            try {
                resumeIfWaitOver(now);
                n = findNext();
                t = nextTime(n, now);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            if (n == null || t < 0 || t > now + 5_000) {
                setAlarm(withWelcome(t));
                CrmPrefs.put("next_send", t);
                log("nothing due now; next alarm in " + (t < 0 ? "none" : ((t - now) / 1000) + " s"));
                AndroidUtilities.runOnUIThread(finish);
                return;
            }
            try {
                prepareAndSend(n, finish);
            } catch (Throwable e) { // whatever happens, the next alarm must be set
                FileLog.e(e);
                setAlarm(now + 10 * 60_000L);
                AndroidUtilities.runOnUIThread(finish);
            }
        });
    }

    /** On IO: builds the text, loads the user, then checks and sends on the UI thread. */
    private static void prepareAndSend(Next n, Runnable finish) {
        CrmDb db = CrmDb.get();
        CrmDb.Person p = db.person(n.account, n.uid);
        if (p == null) {
            skip(n, "person gone");
            reschedule();
            AndroidUtilities.runOnUIThread(finish);
            return;
        }
        int stop = CrmDb.F_EXCLUDED | CrmDb.F_BLOCKED | CrmDb.F_REFUSED | (n.kind == CrmDb.K_REMINDER ? CrmDb.F_PURCHASED : 0);
        if ((p.flags & stop) != 0) {
            skip(n, "excluded");
            reschedule();
            AndroidUtilities.runOnUIThread(finish);
            return;
        }
        String text;
        boolean ai = false;
        if (n.kind == CrmDb.K_REMINDER) {
            if (CrmPrefs.useAiText() && p.aiStage == n.stage && p.aiText != null && !p.aiText.trim().isEmpty()) {
                text = p.aiText.trim(); // written in advance while the app was open; no AI call now
                ai = true;
            } else {
                text = NameFill.fill(CrmPrefs.reminderText(), p.first, p.name, CrmPrefs.greeting());
            }
        } else {
            text = NameFill.fill(n.text, p.first, p.name, CrmPrefs.greeting());
        }
        final String finalText = text;
        final boolean finalAi = ai;
        final long anchor = p.remAnchor;
        final List<FreshCheck.OurSend> ours = db.ourSends(n.account, n.uid);
        if (isFake(n.account)) {
            AndroidUtilities.runOnUIThread(() -> checkThenSend(n, finalText, finalAi, anchor, ours, finish));
            return;
        }
        TLRPC.User cached = MessagesController.getInstance(n.account).getUser(n.uid);
        TLRPC.User user = cached != null ? cached : MessagesStorage.getInstance(n.account).getUserSync(n.uid);
        AndroidUtilities.runOnUIThread(() -> {
            if (user == null) {
                personFailed(n, "user not loaded", finish);
                return;
            }
            MessagesController.getInstance(n.account).putUser(user, true);
            checkThenSend(n, finalText, finalAi, anchor, ours, finish);
        });
    }

    /**
     * UI thread: right before every send, the chat's newest messages are fetched fresh from Telegram
     * (not the local cache): the person may have replied, or the owner may have written from Telegram
     * Desktop or another phone, while this phone slept. If the check cannot be done, nothing is sent.
     */
    private static void checkThenSend(Next n, String text, boolean ai, long anchor, List<FreshCheck.OurSend> ours, Runnable finish) {
        if (isFake(n.account)) {
            // test builds, dry run: fake customers have no chat on Telegram
            long failUid = BuildVars.DEBUG_VERSION ? CrmPrefs.p().getLong("test_fail_uid", 0) : 0;
            if (failUid != 0 && failUid == n.uid) {
                log("check failed (test) uid=" + n.uid);
                personFailed(n, "TEST_CHECK_FAILED", finish);
                return;
            }
            send(n, text, ai, finish);
            return;
        }
        MessagesController mc = MessagesController.getInstance(n.account);
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = mc.getInputPeer(n.uid);
        req.limit = 20;
        long self = UserConfig.getInstance(n.account).getClientUserId();
        boolean[] answered = {false};
        Runnable timeout = () -> {
            if (!answered[0]) {
                answered[0] = true;
                networkFailed(finish); // no answer at all: the phone is offline, not this person's fault
            }
        };
        AndroidUtilities.runOnUIThread(timeout, 30_000);
        log("check uid=" + n.uid);
        ConnectionsManager.getInstance(n.account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (answered[0]) {
                return;
            }
            answered[0] = true;
            AndroidUtilities.cancelRunOnUIThread(timeout);
            TLRPC.TL_error err = error;
            if (BuildVars.DEBUG_VERSION && n.uid == CrmPrefs.p().getLong("test_fail_uid", 0)) {
                err = new TLRPC.TL_error(); // test builds: this person's check always fails
                err.code = 400;
                err.text = "TEST_CHECK_FAILED";
            }
            if (err != null || !(response instanceof TLRPC.messages_Messages)) {
                String why = err != null && err.text != null ? err.text : "no answer";
                if (err != null && err.text != null && (err.text.startsWith("FLOOD_WAIT") || "PEER_FLOOD".equals(err.text))) {
                    stopAll(err.text);
                    reschedule();
                    finish.run();
                    return;
                }
                log("check failed uid=" + n.uid + " " + why);
                personFailed(n, why, finish);
                return;
            }
            networkOk();
            TLRPC.messages_Messages m = (TLRPC.messages_Messages) response;
            if (n.kind == CrmDb.K_REMINDER) {
                List<FreshCheck.Msg> newest = new ArrayList<>();
                Set<Integer> ourIds = new HashSet<>();
                for (TLRPC.Message msg : m.messages) {
                    if (msg == null || msg instanceof TLRPC.TL_messageEmpty || msg instanceof TLRPC.TL_messageService) {
                        continue;
                    }
                    boolean out = msg.out || msg.from_id != null && msg.from_id.user_id == self;
                    newest.add(new FreshCheck.Msg(msg.id, out, msg.date * 1000L, msg.message));
                }
                FreshCheck.Result r = FreshCheck.decide(newest, anchor, ourIds, ours);
                if (r.action == FreshCheck.REPLIED) {
                    // they replied while we slept: end the cycle, no reminder
                    log("person replied, no reminder uid=" + n.uid);
                    long date = r.dateMs;
                    Crm.IO.execute(() -> {
                        ContentValues v = new ContentValues();
                        v.put("rem_anchor", 0);
                        v.put("rem_stage", 0);
                        v.put("retry_n", 0);
                        v.put("retry_at", 0);
                        v.put("last_dir", 1);
                        v.put("last_in", date);
                        v.put("last_ts", date);
                        CrmDb.get().update(n.account, n.uid, v);
                        CrmUi.changed();
                        reschedule();
                    });
                    finish.run();
                    return;
                }
                if (r.action == FreshCheck.OWNER_WROTE) {
                    // the owner wrote again (any device): no reminder, the cycle restarts from that message
                    log("owner wrote after the last reminder, cycle restarts uid=" + n.uid);
                    long date = r.dateMs;
                    Crm.IO.execute(() -> {
                        ContentValues v = new ContentValues();
                        v.put("rem_anchor", date);
                        v.put("rem_stage", 0);
                        v.put("retry_n", 0);
                        v.put("retry_at", 0);
                        v.put("ai_text", "");
                        v.put("ai_stage", -1);
                        v.put("last_dir", 2);
                        v.put("last_out", date);
                        v.put("last_ts", date);
                        CrmDb.get().update(n.account, n.uid, v);
                        CrmUi.changed();
                        reschedule();
                    });
                    finish.run();
                    return;
                }
            }
            if (!CrmPrefs.pausedReason().isEmpty() || !CrmPrefs.enabled()) {
                finish.run();
                return;
            }
            send(n, text, ai, finish);
        }));
    }

    /**
     * This person's check failed: they wait 2, 5, 15, 45 min (people behind them go first); after
     * {@link Retry#PERSON_TRIES} failures the message is marked failed with the reason (Today panel).
     */
    private static void personFailed(Next n, String why, Runnable finish) {
        long now = System.currentTimeMillis();
        Crm.IO.execute(() -> {
            try {
                CrmDb db = CrmDb.get();
                if (n.kind == CrmDb.K_BULK) {
                    CrmDb.Out o = db.out(n.outId);
                    int tries = (o == null ? 0 : o.tries) + 1;
                    long wait = Retry.personWait(tries, CrmPrefs.retryScale());
                    if (wait < 0) {
                        db.setOutStatus(n.outId, CrmDb.S_FAILED, now, "Not sent: " + why + " (" + tries + " tries)");
                        finishCampsIfDone();
                        log("bulk failed for good uid=" + n.uid);
                    } else {
                        db.retryOut(n.outId, now + wait, tries, why);
                        log("bulk retry uid=" + n.uid + " in " + wait / 1000 + " s");
                    }
                } else {
                    CrmDb.Person p = db.person(n.account, n.uid);
                    int tries = (p == null ? 0 : p.retryN) + 1;
                    long wait = Retry.personWait(tries, CrmPrefs.retryScale());
                    ContentValues v = new ContentValues();
                    if (wait < 0) {
                        CrmDb.Out o = new CrmDb.Out();
                        o.acc = n.account;
                        o.uid = n.uid;
                        o.kind = CrmDb.K_REMINDER;
                        o.stage = n.stage;
                        o.status = CrmDb.S_FAILED;
                        o.sent = now;
                        o.due = now;
                        o.err = "Not sent: " + why + " (" + tries + " tries)";
                        db.addOut(o);
                        v.put("rem_anchor", 0); // stop this person's cycle; the owner's next message starts a new one
                        v.put("rem_stage", 0);
                        v.put("retry_n", 0);
                        v.put("retry_at", 0);
                        log("reminder failed for good uid=" + n.uid);
                    } else {
                        v.put("retry_n", tries);
                        v.put("retry_at", now + wait);
                        log("reminder retry uid=" + n.uid + " in " + wait / 1000 + " s");
                    }
                    db.update(n.account, n.uid, v);
                }
                CrmUi.changed();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            reschedule();
        });
        finish.run();
    }

    /** No answer at all (offline): everyone waits 1, 2, 4 … 30 min; nobody is marked failed. */
    private static void networkFailed(Runnable finish) {
        int f = CrmPrefs.netFailures() + 1;
        long wait = Retry.networkWait(f);
        CrmPrefs.setNetWait(f, System.currentTimeMillis() + wait);
        log("no connection, waiting " + wait / 1000 + " s");
        reschedule();
        finish.run();
    }

    private static void networkOk() {
        if (CrmPrefs.netFailures() != 0 || CrmPrefs.netWaitUntil() != 0) {
            CrmPrefs.setNetWait(0, 0);
        }
    }

    private static void send(Next n, String text, boolean ai, Runnable finish) {
        if (org.telegram.messenger.BuildVars.DEBUG_VERSION && CrmPrefs.p().getBoolean("test_flood", false)) {
            // test builds: behave exactly as if Telegram answered FLOOD_WAIT to this send (nothing is sent)
            CrmPrefs.put("test_flood", false);
            Pending pd = new Pending();
            pd.account = n.account;
            pd.uid = n.uid;
            pd.kind = n.kind;
            pd.stage = n.stage;
            pd.outId = n.outId;
            pd.text = text;
            pd.startedAt = SystemClock.elapsedRealtime();
            pd.done = finish;
            pd.observer = (id, account, args) -> {
            };
            pending = pd;
            complete(pd, CrmPrefs.testFast() ? "FLOOD_WAIT_60" : "FLOOD_WAIT_420");
            return;
        }
        Pending pd = new Pending();
        pd.account = n.account;
        pd.uid = n.uid;
        pd.kind = n.kind;
        pd.stage = n.stage;
        pd.outId = n.outId;
        pd.ai = ai;
        pd.text = text;
        pd.startedAt = SystemClock.elapsedRealtime();
        pd.done = finish;
        pending = pd;
        if (isFake(n.account)) {
            // test builds, dry run: "sent" after a second, nothing reaches Telegram
            pd.observer = (id, account, args) -> {
            };
            sendText(n.account, n.uid, text);
            AndroidUtilities.runOnUIThread(() -> complete(pd, null), 1000);
            return;
        }
        pd.observer = (id, account, args) -> {
            if (id == NotificationCenter.messageReceivedByServer && account == pd.account && args.length > 3
                    && args[3] instanceof Long && (Long) args[3] == pd.uid) {
                if (args[1] instanceof Integer) {
                    pd.msgId = (Integer) args[1]; // lets the next check tell our reminder from the owner's messages
                }
                complete(pd, null);
            }
        };
        NotificationCenter.getInstance(n.account).addObserver(pd.observer, NotificationCenter.messageReceivedByServer);
        AndroidUtilities.runOnUIThread(() -> complete(pd, "unconfirmed"), CONFIRM_TIMEOUT_MS);
        autoText.put(n.account + ":" + n.uid, text);
        sendText(n.account, n.uid, text);
    }

    /** UI thread. error null = delivered to the server. */
    private static void complete(Pending pd, String error) {
        if (pd.finished) {
            return;
        }
        pd.finished = true;
        if (!isFake(pd.account)) {
            try {
                NotificationCenter.getInstance(pd.account).removeObserver(pd.observer, NotificationCenter.messageReceivedByServer);
            } catch (Throwable ignore) {
            }
        }
        log("send done uid=" + pd.uid + " " + (error == null ? "sent" : error));
        boolean hardStop = error != null && (error.startsWith("FLOOD_WAIT") || error.equals("PEER_FLOOD") || error.startsWith("SLOWMODE"));
        boolean personGone = isPersonGone(error);
        long now = System.currentTimeMillis();
        Crm.IO.execute(() -> {
            CrmDb db = CrmDb.get();
            // "unconfirmed" counts as sent: Telegram keeps retrying on its own and a second copy would be worse
            int status = error == null || "unconfirmed".equals(error) ? CrmDb.S_SENT : (personGone ? CrmDb.S_SKIPPED : CrmDb.S_FAILED);
            if (pd.kind == CrmDb.K_REMINDER) {
                if (!hardStop) {
                    CrmDb.Out o = new CrmDb.Out();
                    o.acc = pd.account;
                    o.uid = pd.uid;
                    o.kind = CrmDb.K_REMINDER;
                    o.stage = pd.stage;
                    o.text = pd.text;
                    o.ai = pd.ai;
                    o.status = status;
                    o.sent = now;
                    o.due = now;
                    o.msgId = pd.msgId;
                    long id = db.addOut(o);
                    if (error != null) {
                        db.setOutStatus(id, status, now, error);
                    }
                    ContentValues v = new ContentValues();
                    if (status == CrmDb.S_SENT) {
                        v.put("rem_stage", pd.stage + 1);
                    } else {
                        v.put("rem_anchor", 0); // cannot reach this person: stop their cycle
                        v.put("rem_stage", 0);
                    }
                    v.put("retry_n", 0);
                    v.put("retry_at", 0);
                    v.put("ai_text", "");
                    v.put("ai_stage", -1);
                    db.update(pd.account, pd.uid, v);
                }
            } else if (pd.kind == CrmDb.K_BULK && !hardStop) {
                db.setOutStatus(pd.outId, status, now, error);
                if (pd.msgId != 0) {
                    db.setOutMsgId(pd.outId, pd.msgId);
                }
                finishCampsIfDone();
            }
            CrmUi.changed();
            reschedule();
        });
        if (hardStop) {
            stopAll(error);
        }
        if (pd.done != null) {
            pd.done.run();
        }
    }

    private static void finishCampsIfDone() {
        CrmDb.get().getWritableDatabase().execSQL("UPDATE camp SET status=" + CrmDb.C_DONE + " WHERE status=" + CrmDb.C_ACTIVE
                + " AND NOT EXISTS (SELECT 1 FROM outbox o WHERE o.camp=camp.id AND o.status=" + CrmDb.S_QUEUED + ")");
    }

    private static void skip(Next n, String why) {
        CrmDb db = CrmDb.get();
        if (n.kind == CrmDb.K_BULK) {
            db.setOutStatus(n.outId, CrmDb.S_SKIPPED, System.currentTimeMillis(), why);
            finishCampsIfDone();
        } else {
            ContentValues v = new ContentValues();
            v.put("rem_anchor", 0);
            v.put("rem_stage", 0);
            db.update(n.account, n.uid, v);
        }
    }

    /**
     * Telegram said "slow down": stop everything and show it in the panel. A flood wait ("wait N
     * seconds") resumes by itself when it is over (plus a minute); a spam limit (PEER_FLOOD) stays
     * stopped until the owner resumes it.
     */
    static void stopAll(String error) {
        int secs = Retry.floodSeconds(error);
        long until = secs > 0 ? System.currentTimeMillis() + secs * 1000L + 60_000L : 0;
        CrmPrefs.setPaused(error, until);
        log("stopped by Telegram: " + error + (until > 0 ? ", resumes in " + (until - System.currentTimeMillis()) / 1000 + " s" : ", owner resumes"));
        if (until > 0) {
            setAlarm(until);
            CrmPrefs.put("next_send", until);
        } else {
            setAlarm(-1);
        }
        CrmUi.changed();
    }

    public static void resume() {
        CrmPrefs.setPaused("");
        reschedule();
        Welcome.retryNow();
    }

    /** Hook in AlertsCreator.processError: every Telegram error passes here; ours are the sends in progress. */
    public static void onSendError(int account, TLRPC.TL_error error, TLObject request) {
        try {
            long peer = 0;
            if (request instanceof TLRPC.TL_messages_sendMessage) {
                TLRPC.InputPeer ip = ((TLRPC.TL_messages_sendMessage) request).peer;
                peer = ip == null ? 0 : ip.user_id;
            }
            if (peer != 0 && error != null && error.text != null) {
                Welcome.onSendError(account, error.text, peer);
            }
            Pending pd = pending;
            if (pd == null || pd.finished || pd.account != account || error == null || error.text == null) {
                return;
            }
            if (peer == pd.uid) {
                AndroidUtilities.runOnUIThread(() -> complete(pd, error.text));
            }
        } catch (Throwable ignore) {
        }
    }

    /** For the panel. */
    public static String describeNext() {
        long t = CrmPrefs.p().getLong("next_send", -1);
        if (t <= 0) {
            return "";
        }
        return android.text.format.DateFormat.format("d MMM, HH:mm", t).toString();
    }

    static boolean isOutgoing(MessageObject m) {
        return m != null && m.isOut();
    }
}

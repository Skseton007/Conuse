/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;
import android.database.Cursor;

import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.LeadScore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Owner actions and numbers on top of {@link CrmDb}. Call on {@link Crm#IO}. */
public final class CrmData {

    private CrmData() {
    }

    private static CrmDb db() {
        return CrmDb.get();
    }

    /** A customer whose name or @username matches (for "X sent me"). 0 = none. */
    public static long findByName(int acc, String name, long notUid) {
        if (name == null || name.trim().length() < 2) {
            return 0;
        }
        String n = name.trim().toLowerCase(Locale.ROOT);
        if (n.startsWith("@")) {
            n = n.substring(1);
            return db().scalar("SELECT uid FROM person WHERE acc=? AND lower(uname)=? AND uid<>? LIMIT 1", CrmDb.args(acc, n, notUid));
        }
        return db().scalar("SELECT uid FROM person WHERE acc=? AND uid<>? AND (name_key LIKE ? OR lower(first)=?) ORDER BY last_ts DESC LIMIT 1",
                CrmDb.args(acc, notUid, n + "%", n));
    }

    public static void recomputeScore(int acc, long uid) {
        CrmDb.Person p = db().person(acc, uid);
        if (p == null) {
            return;
        }
        int days = p.lastIn > 0 ? CrmTime.daysBetween(p.lastIn, System.currentTimeMillis(), null) : -1;
        ContentValues v = new ContentValues();
        v.put("score", LeadScore.score(p.ins, p.priceN, p.payN, days, p.has(CrmDb.F_PAYPENDING), p.has(CrmDb.F_PURCHASED),
                p.has(CrmDb.F_REFUSED), p.has(CrmDb.F_BLOCKED)));
        db().update(acc, uid, v);
    }

    /** Purchased: reminders stop for good, the sale is recorded, payment-pending ends. */
    public static void markPurchased(int acc, long uid, String course, double amount) {
        CrmDb.Person p = db().person(acc, uid);
        if (p == null) {
            return;
        }
        db().setTag(acc, uid, CrmDb.TAG_PURCHASED, true, false);
        ContentValues v = new ContentValues();
        v.put("flags", (p.flags | CrmDb.F_PURCHASED) & ~CrmDb.F_PAYPENDING);
        v.put("rem_anchor", 0);
        v.put("rem_stage", 0);
        v.put("ai_text", "");
        v.put("ai_stage", -1);
        if (course != null && !course.trim().isEmpty() && !p.courses.toLowerCase(Locale.ROOT).contains(course.trim().toLowerCase(Locale.ROOT))) {
            v.put("courses", p.courses.isEmpty() ? course.trim() : p.courses + ", " + course.trim());
        }
        db().update(acc, uid, v);
        if (course != null && !course.trim().isEmpty() || amount > 0) {
            db().addPurchase(acc, uid, course == null ? "" : course.trim(), amount, System.currentTimeMillis());
        }
        // queued bulk messages to this person are dropped too
        db().getWritableDatabase().execSQL("UPDATE outbox SET status=" + CrmDb.S_SKIPPED + ", err='purchased' WHERE acc=? AND uid=? AND status="
                + CrmDb.S_QUEUED, new Object[]{acc, uid});
        recomputeScore(acc, uid);
        CrmSender.reschedule();
        CrmUi.changed();
    }

    /** Owner removed the Purchased tag (purchase records stay). */
    public static void unmarkPurchased(int acc, long uid) {
        db().setTag(acc, uid, CrmDb.TAG_PURCHASED, false, false);
        db().setFlag(acc, uid, CrmDb.F_PURCHASED, false);
        recomputeScore(acc, uid);
        CrmUi.changed();
    }

    public static void setTag(int acc, long uid, long tag, boolean on) {
        if (tag == CrmDb.TAG_PURCHASED && !on) {
            unmarkPurchased(acc, uid);
            return;
        }
        db().setTag(acc, uid, tag, on, false);
        CrmUi.changed();
    }

    public static void setFlag(int acc, long uid, int flag, boolean on) {
        db().setFlag(acc, uid, flag, on);
        if (flag == CrmDb.F_BLOCKED || flag == CrmDb.F_EXCLUDED || flag == CrmDb.F_REFUSED) {
            if (on) {
                db().getWritableDatabase().execSQL("UPDATE outbox SET status=" + CrmDb.S_SKIPPED + ", err='excluded' WHERE acc=? AND uid=? AND status="
                        + CrmDb.S_QUEUED, new Object[]{acc, uid});
            }
            recomputeScore(acc, uid);
            CrmSender.reschedule();
        }
        CrmUi.changed();
    }

    public static void setText(int acc, long uid, String column, String value) {
        ContentValues v = new ContentValues();
        v.put(column, value == null ? "" : value.trim());
        db().update(acc, uid, v);
        CrmUi.changed();
    }

    public static void setFollowUp(int acc, long uid, int dayKey) {
        ContentValues v = new ContentValues();
        v.put("follow_day", dayKey);
        db().update(acc, uid, v);
        CrmUi.changed();
    }

    // ------------------------------------------------------------------ numbers

    public static final class Stats {
        public int messagedToday, newToday, replyPending, purchases, waiting, total;
        public long remindersSent, remindersReplied, fixedSent, fixedReplied, aiSent, aiReplied;
        public int newWeek, newMonth, buyWeek, buyMonth;
        public double salesToday, salesWeek, salesMonth;
        public String topCourse = "";
        public double topCourseAmount;
        public int topCourseCount;
        public final List<CrmDb.Tag> tags = new ArrayList<>();
        public final List<String[]> referrers = new ArrayList<>(); // name, count
        public final List<CrmDb.Person> waitingPeople = new ArrayList<>();
        public int complaints, payPending, followToday, promisesToday, refused;
    }

    private static String acc(int[] slots) {
        if (slots.length == 0) {
            return " AND 1=0";
        }
        StringBuilder b = new StringBuilder(" AND acc IN (");
        for (int i = 0; i < slots.length; i++) {
            b.append(i == 0 ? "" : ",").append(slots[i]);
        }
        return b.append(")").toString();
    }

    public static Stats stats() {
        long now = System.currentTimeMillis();
        long day = CrmTime.startOfDay(now);
        long week = CrmTime.startOfWeek(now, null);
        long month = CrmTime.startOfMonth(now, null);
        String a = acc(Crm.listSlots());
        String nb = " AND (flags & " + CrmDb.F_BLOCKED + ")=0";
        CrmDb d = db();
        Stats s = new Stats();
        s.total = (int) d.scalar("SELECT COUNT(*) FROM person WHERE 1=1" + nb + a);
        s.messagedToday = (int) d.scalar("SELECT COUNT(*) FROM person WHERE last_in>=?" + nb + a, String.valueOf(day));
        s.newToday = (int) d.scalar("SELECT COUNT(*) FROM person WHERE first_ts>=?" + nb + a, String.valueOf(day));
        s.replyPending = (int) d.scalar("SELECT COUNT(*) FROM person WHERE " + CrmDb.pendingSql(now) + nb + a);
        s.waiting = (int) d.scalar("SELECT COUNT(*) FROM person WHERE " + CrmDb.waitingSql(now) + nb + a);
        s.purchases = (int) d.scalar("SELECT COUNT(*) FROM purchase WHERE 1=1" + a);
        s.complaints = (int) d.scalar("SELECT COUNT(*) FROM person WHERE (flags & " + CrmDb.F_COMPLAINT + ")!=0" + nb + a);
        s.payPending = (int) d.scalar("SELECT COUNT(*) FROM person WHERE (flags & " + CrmDb.F_PAYPENDING + ")!=0 AND (flags & " + CrmDb.F_PURCHASED + ")=0" + nb + a);
        s.refused = (int) d.scalar("SELECT COUNT(*) FROM person WHERE (flags & " + CrmDb.F_REFUSED + ")!=0" + nb + a);
        s.followToday = (int) d.scalar("SELECT COUNT(*) FROM person WHERE follow_day>0 AND follow_day<=?" + nb + a, String.valueOf(CrmTime.dayKey(now)));
        s.promisesToday = (int) d.scalar("SELECT COUNT(*) FROM promise WHERE done=0 AND day<=?" + a, String.valueOf(CrmTime.dayKey(now)));
        String rem = " FROM outbox WHERE kind=" + CrmDb.K_REMINDER + " AND status=" + CrmDb.S_SENT + a;
        s.remindersSent = d.scalar("SELECT COUNT(*)" + rem);
        s.remindersReplied = d.scalar("SELECT COUNT(*)" + rem + " AND replied=1");
        s.fixedSent = d.scalar("SELECT COUNT(*)" + rem + " AND ai=0");
        s.fixedReplied = d.scalar("SELECT COUNT(*)" + rem + " AND ai=0 AND replied=1");
        s.aiSent = d.scalar("SELECT COUNT(*)" + rem + " AND ai=1");
        s.aiReplied = d.scalar("SELECT COUNT(*)" + rem + " AND ai=1 AND replied=1");
        s.newWeek = (int) d.scalar("SELECT COUNT(*) FROM person WHERE first_ts>=?" + nb + a, String.valueOf(week));
        s.newMonth = (int) d.scalar("SELECT COUNT(*) FROM person WHERE first_ts>=?" + nb + a, String.valueOf(month));
        s.buyWeek = (int) d.scalar("SELECT COUNT(*) FROM purchase WHERE ts>=?" + a, String.valueOf(week));
        s.buyMonth = (int) d.scalar("SELECT COUNT(*) FROM purchase WHERE ts>=?" + a, String.valueOf(month));
        s.salesToday = d.scalarD("SELECT SUM(amount) FROM purchase WHERE ts>=?" + a, String.valueOf(day));
        s.salesWeek = d.scalarD("SELECT SUM(amount) FROM purchase WHERE ts>=?" + a, String.valueOf(week));
        s.salesMonth = d.scalarD("SELECT SUM(amount) FROM purchase WHERE ts>=?" + a, String.valueOf(month));
        try (Cursor c = d.getReadableDatabase().rawQuery("SELECT course, COUNT(*), SUM(amount) FROM purchase WHERE course<>''" + a
                + " GROUP BY lower(course) ORDER BY COUNT(*) DESC, SUM(amount) DESC LIMIT 1", null)) {
            if (c.moveToFirst()) {
                s.topCourse = c.getString(0);
                s.topCourseCount = c.getInt(1);
                s.topCourseAmount = c.getDouble(2);
            }
        }
        s.tags.addAll(d.tags(true));
        try (Cursor c = d.getReadableDatabase().rawQuery("SELECT ref_name, COUNT(*) FROM person WHERE ref_name<>''" + nb + a
                + " GROUP BY lower(ref_name) ORDER BY COUNT(*) DESC LIMIT 5", null)) {
            while (c.moveToNext()) {
                s.referrers.add(new String[]{c.getString(0), String.valueOf(c.getInt(1))});
            }
        }
        CrmDb.Filter f = new CrmDb.Filter();
        f.list = CrmDb.L_WAITING;
        f.accounts = Crm.listSlots();
        List<CrmDb.Person> w = d.page(f, 0, now);
        for (int i = 0; i < Math.min(5, w.size()); i++) {
            s.waitingPeople.add(w.get(i));
        }
        return s;
    }

    /** Today's report card: kept until the day changes, then replaced (yesterday's removed). */
    public static JSONObject todayCard() {
        long now = System.currentTimeMillis();
        int day = CrmTime.dayKey(now);
        try {
            String saved = db().card(day);
            JSONObject card = saved == null ? new JSONObject() : new JSONObject(saved);
            if (saved == null) {
                card.put("day", day);
                card.put("created", now);
            }
            // numbers are fresh every time the card is shown; the card itself belongs to the day
            String a = acc(Crm.listSlots());
            String nb = " AND (flags & " + CrmDb.F_BLOCKED + ")=0";
            long start = CrmTime.startOfDay(now);
            card.put("new", db().scalar("SELECT COUNT(*) FROM person WHERE first_ts>=?" + nb + a, String.valueOf(start)));
            card.put("pending", db().scalar("SELECT COUNT(*) FROM person WHERE " + CrmDb.pendingSql(now) + nb + a));
            JSONArray follow = new JSONArray();
            try (Cursor c = db().getReadableDatabase().rawQuery("SELECT acc, uid, name FROM person WHERE follow_day>0 AND follow_day<=?" + nb + a
                    + " UNION SELECT p.acc, p.uid, q.name FROM promise p JOIN person q ON q.acc=p.acc AND q.uid=p.uid WHERE p.done=0 AND p.day<=?"
                    + " LIMIT 30", CrmDb.args(day, day))) {
                while (c.moveToNext()) {
                    follow.put(new JSONObject().put("acc", c.getInt(0)).put("uid", c.getLong(1)).put("name", c.getString(2)));
                }
            }
            card.put("follow", follow);
            db().putCard(day, card.toString());
            return card;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static String money(double v) {
        if (v == Math.rint(v)) {
            return String.format(Locale.US, "₹%,d", (long) v);
        }
        return String.format(Locale.US, "₹%,.2f", v);
    }
}

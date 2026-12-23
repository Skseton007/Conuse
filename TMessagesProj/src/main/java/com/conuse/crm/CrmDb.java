/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.List;

/**
 * The CRM's own SQLite file {@code databases/conuse_crm.db}. It is not Telegram's cache4.db and
 * not in the cache folder, so "Clear cache" and "Clear local database" never touch it. Lists are
 * read a page at a time ({@link #PAGE}); nothing loads the whole table.
 *
 * Call from {@link Crm#IO} (one background thread) only.
 */
public final class CrmDb extends SQLiteOpenHelper {

    public static final String FILE = "conuse_crm.db";
    public static final int PAGE = 60;
    /** A message they sent longer ago than this no longer counts as "waiting for your reply". */
    public static final int PENDING_DAYS = 30;

    /** SQL: needs the owner's reply (recent last message from them, or the owner's own marker). */
    public static String pendingSql(long now) {
        return "((last_dir = 1 AND last_in >= " + (now - PENDING_DAYS * 86_400_000L) + ") OR (flags & " + F_PENDING + ") != 0)";
    }

    /** SQL: they wrote last, recently. */
    public static String waitingSql(long now) {
        return "(last_dir = 1 AND last_in >= " + (now - PENDING_DAYS * 86_400_000L) + ")";
    }

    // person.flags
    public static final int F_EXCLUDED = 1;     // never any reminder or bulk message
    public static final int F_BLOCKED = 2;      // block list: hidden from counts and lists
    public static final int F_REFUSED = 4;      // said "don't message me": nothing automatic, owner decides
    public static final int F_COMPLAINT = 8;    // angry/complaint: red marker on top
    public static final int F_PENDING = 16;     // owner's own "needs my reply" marker
    public static final int F_PURCHASED = 32;
    public static final int F_PAYPENDING = 64;  // chose a course + got the price, not paid
    public static final int F_OLD = 128;        // found by the first scan
    public static final int F_SCANNED = 256;    // history details read once

    // built-in tags
    public static final long TAG_NEW = 1, TAG_INTERESTED = 2, TAG_PURCHASED = 3, TAG_OLD = 4;

    // outbox.kind
    public static final int K_REMINDER = 1, K_BULK = 2, K_WELCOME = 3, K_BUSY = 4, K_QUICK = 5;
    // outbox.status
    public static final int S_QUEUED = 0, S_SENT = 1, S_SKIPPED = 2, S_FAILED = 3;

    private static CrmDb instance;

    /** Everything stored for one slot gets another slot number. */
    void moveAccount(int from, int to) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String table : new String[]{"person", "ptag", "pfield", "purchase", "outbox", "promise", "welcome"}) {
                db.execSQL("UPDATE OR REPLACE " + table + " SET acc=" + to + " WHERE acc=" + from);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public static synchronized CrmDb get() {
        if (instance == null) {
            instance = new CrmDb(ApplicationLoader.applicationContext);
        }
        return instance;
    }

    /** After a restore replaced the file. */
    public static synchronized void reopen() {
        if (instance != null) {
            instance.close();
            instance = null;
        }
    }

    private CrmDb(Context context) {
        super(context, FILE, null, 3); // 2: per-person retry (retry_n, retry_at), outbox tries; 3: welcome queue
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE person (acc INTEGER NOT NULL, uid INTEGER NOT NULL, name TEXT, uname TEXT, first TEXT, name_key TEXT,"
                + " first_ts INTEGER DEFAULT 0, last_ts INTEGER DEFAULT 0, last_in INTEGER DEFAULT 0, last_out INTEGER DEFAULT 0,"
                + " last_dir INTEGER DEFAULT 0, last_text TEXT, msgs INTEGER DEFAULT 0, ins INTEGER DEFAULT 0,"
                + " price_n INTEGER DEFAULT 0, pay_n INTEGER DEFAULT 0, flags INTEGER DEFAULT 0, score INTEGER DEFAULT 0,"
                + " ref_uid INTEGER DEFAULT 0, ref_name TEXT, note TEXT, follow_day INTEGER DEFAULT 0, courses TEXT, pay_course TEXT,"
                + " added INTEGER DEFAULT 0, summary TEXT, summary_ts INTEGER DEFAULT 0, rem_anchor INTEGER DEFAULT 0,"
                + " rem_stage INTEGER DEFAULT 0, ai_text TEXT, ai_stage INTEGER DEFAULT -1, busy_ts INTEGER DEFAULT 0, ai_check INTEGER DEFAULT 0,"
                + " retry_n INTEGER DEFAULT 0, retry_at INTEGER DEFAULT 0,"
                + " PRIMARY KEY (acc, uid))");
        db.execSQL("CREATE INDEX person_last ON person (last_ts)");
        db.execSQL("CREATE INDEX person_score ON person (score)");
        db.execSQL("CREATE INDEX person_name ON person (name_key)");
        db.execSQL("CREATE INDEX person_rem ON person (rem_anchor)");
        db.execSQL("CREATE TABLE tag (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE, builtin INTEGER DEFAULT 0, color INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE ptag (acc INTEGER, uid INTEGER, tag INTEGER, ts INTEGER, by_ai INTEGER DEFAULT 0, PRIMARY KEY (acc, uid, tag))");
        db.execSQL("CREATE INDEX ptag_tag ON ptag (tag)");
        db.execSQL("CREATE TABLE field (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE)");
        db.execSQL("CREATE TABLE pfield (acc INTEGER, uid INTEGER, field INTEGER, value TEXT, PRIMARY KEY (acc, uid, field))");
        db.execSQL("CREATE TABLE purchase (id INTEGER PRIMARY KEY AUTOINCREMENT, acc INTEGER, uid INTEGER, course TEXT, amount REAL, ts INTEGER)");
        db.execSQL("CREATE INDEX purchase_ts ON purchase (ts)");
        db.execSQL("CREATE TABLE outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, acc INTEGER, uid INTEGER, kind INTEGER, stage INTEGER DEFAULT 0,"
                + " camp INTEGER DEFAULT 0, text TEXT, ai INTEGER DEFAULT 0, due INTEGER DEFAULT 0, status INTEGER DEFAULT 0,"
                + " sent INTEGER DEFAULT 0, msg_id INTEGER DEFAULT 0, replied INTEGER DEFAULT 0, err TEXT, tries INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX outbox_status ON outbox (status, due)");
        db.execSQL("CREATE INDEX outbox_person ON outbox (acc, uid)");
        db.execSQL("CREATE TABLE camp (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, text TEXT, created INTEGER, start INTEGER, status INTEGER DEFAULT 0, total INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE promise (id INTEGER PRIMARY KEY AUTOINCREMENT, acc INTEGER, uid INTEGER, text TEXT, day INTEGER, mine INTEGER, done INTEGER DEFAULT 0, ts INTEGER)");
        db.execSQL("CREATE INDEX promise_day ON promise (day)");
        db.execSQL("CREATE TABLE card (day INTEGER PRIMARY KEY, json TEXT)");
        createWelcome(db);
        insertTag(db, TAG_NEW, "New", 0xFF34C759);
        insertTag(db, TAG_INTERESTED, "Interested", 0xFF007AFF);
        insertTag(db, TAG_PURCHASED, "Purchased", 0xFFAF52DE);
        insertTag(db, TAG_OLD, "Old customer", 0xFFFF9500);
    }

    /** One row per person: their latest visit and what became of the welcome message ({@link Welcome}). */
    private static void createWelcome(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS welcome (acc INTEGER NOT NULL, uid INTEGER NOT NULL, trig_ts INTEGER DEFAULT 0, seen_id INTEGER DEFAULT 0,"
                + " seen_ts INTEGER DEFAULT 0, state INTEGER DEFAULT 0, tries INTEGER DEFAULT 0, next_at INTEGER DEFAULT 0, why TEXT,"
                + " done_ts INTEGER DEFAULT 0, PRIMARY KEY (acc, uid))");
        db.execSQL("CREATE INDEX IF NOT EXISTS welcome_open ON welcome (state, next_at)");
    }

    private static void insertTag(SQLiteDatabase db, long id, String name, int color) {
        ContentValues v = new ContentValues();
        v.put("id", id);
        v.put("name", name);
        v.put("builtin", 1);
        v.put("color", color);
        db.insert("tag", null, v);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE person ADD COLUMN retry_n INTEGER DEFAULT 0");
            db.execSQL("ALTER TABLE person ADD COLUMN retry_at INTEGER DEFAULT 0");
            db.execSQL("ALTER TABLE outbox ADD COLUMN tries INTEGER DEFAULT 0");
        }
        if (oldVersion < 3) {
            createWelcome(db);
        }
    }

    // ------------------------------------------------------------------ people

    public static final class Person {
        public int acc;
        public long uid;
        public String name = "", uname = "", first = "";
        public long firstTs, lastTs, lastIn, lastOut;
        public int lastDir; // 1 = they wrote last, 2 = owner wrote last
        public String lastText = "";
        public int msgs, ins, priceN, payN, flags, score;
        public long refUid;
        public String refName = "", note = "", courses = "", payCourse = "", summary = "";
        public int followDay;
        public long added, summaryTs, remAnchor;
        public int remStage;
        public String aiText = "";
        public int aiStage = -1;
        public long busyTs;
        /** Failed pre-send checks of the current reminder, and when the next try may happen. */
        public int retryN;
        public long retryAt;

        public boolean has(int flag) {
            return (flags & flag) != 0;
        }

        public boolean replyPending() {
            return waiting() || has(F_PENDING);
        }

        public boolean waiting() {
            return lastDir == 1 && lastIn >= System.currentTimeMillis() - PENDING_DAYS * 86_400_000L;
        }

        public String key() {
            return acc + ":" + uid;
        }
    }

    static Person read(Cursor c) {
        Person p = new Person();
        p.acc = c.getInt(c.getColumnIndexOrThrow("acc"));
        p.uid = c.getLong(c.getColumnIndexOrThrow("uid"));
        p.name = s(c, "name");
        p.uname = s(c, "uname");
        p.first = s(c, "first");
        p.firstTs = l(c, "first_ts");
        p.lastTs = l(c, "last_ts");
        p.lastIn = l(c, "last_in");
        p.lastOut = l(c, "last_out");
        p.lastDir = (int) l(c, "last_dir");
        p.lastText = s(c, "last_text");
        p.msgs = (int) l(c, "msgs");
        p.ins = (int) l(c, "ins");
        p.priceN = (int) l(c, "price_n");
        p.payN = (int) l(c, "pay_n");
        p.flags = (int) l(c, "flags");
        p.score = (int) l(c, "score");
        p.refUid = l(c, "ref_uid");
        p.refName = s(c, "ref_name");
        p.note = s(c, "note");
        p.followDay = (int) l(c, "follow_day");
        p.courses = s(c, "courses");
        p.payCourse = s(c, "pay_course");
        p.added = l(c, "added");
        p.summary = s(c, "summary");
        p.summaryTs = l(c, "summary_ts");
        p.remAnchor = l(c, "rem_anchor");
        p.remStage = (int) l(c, "rem_stage");
        p.aiText = s(c, "ai_text");
        p.aiStage = (int) l(c, "ai_stage");
        p.busyTs = l(c, "busy_ts");
        p.retryN = (int) l(c, "retry_n");
        p.retryAt = l(c, "retry_at");
        return p;
    }

    private static String s(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        if (i < 0 || c.isNull(i)) {
            return "";
        }
        return c.getString(i);
    }

    private static long l(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? 0 : c.getLong(i);
    }

    public Person person(int acc, long uid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM person WHERE acc=? AND uid=?", args(acc, uid))) {
            return c.moveToFirst() ? read(c) : null;
        }
    }

    /** Creates the row if missing; returns true when it is new. */
    public boolean ensure(int acc, long uid, String name, String first, String uname) {
        ContentValues v = new ContentValues();
        v.put("acc", acc);
        v.put("uid", uid);
        v.put("name", name);
        v.put("first", first);
        v.put("uname", uname);
        v.put("name_key", key(name, uname));
        v.put("added", System.currentTimeMillis());
        long id = getWritableDatabase().insertWithOnConflict("person", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        if (id == -1) {
            ContentValues u = new ContentValues();
            u.put("name", name);
            u.put("first", first);
            u.put("uname", uname);
            u.put("name_key", key(name, uname));
            getWritableDatabase().update("person", u, "acc=? AND uid=?", args(acc, uid));
            return false;
        }
        return true;
    }

    static String key(String name, String uname) {
        return ((name == null ? "" : name) + " " + (uname == null ? "" : uname)).toLowerCase(java.util.Locale.ROOT);
    }

    public void update(int acc, long uid, ContentValues v) {
        getWritableDatabase().update("person", v, "acc=? AND uid=?", args(acc, uid));
    }

    public void setFlag(int acc, long uid, int flag, boolean on) {
        getWritableDatabase().execSQL(on
                ? "UPDATE person SET flags = flags | ? WHERE acc=? AND uid=?"
                : "UPDATE person SET flags = flags & ~? WHERE acc=? AND uid=?", new Object[]{flag, acc, uid});
    }

    public static String[] args(Object... a) {
        String[] out = new String[a.length];
        for (int i = 0; i < a.length; i++) {
            out[i] = String.valueOf(a[i]);
        }
        return out;
    }

    // ------------------------------------------------------------------ lists

    public static final int L_ALL = 0, L_PENDING = 1, L_OLD = 2, L_COLD = 3, L_PAYPENDING = 4, L_COMPLAINTS = 5,
            L_EXCLUDED = 6, L_BLOCKED = 7, L_HOT = 8, L_WAITING = 9, L_PURCHASED = 10, L_REFUSED = 11, L_FOLLOW_TODAY = 12;
    public static final int SORT_RECENT = 0, SORT_SCORE = 1, SORT_NAME = 2, SORT_OLDEST = 3;

    public static final class Filter {
        public int list = L_ALL;
        public String query = "";
        public long tag;
        /** last message between these (ms), 0 = open */
        public long from, to;
        public int sort = SORT_RECENT;
        /** L_COLD: quiet for at least this many days */
        public int coldDays = 60;
        /** limit to these accounts (slot numbers); empty = all */
        public int[] accounts = new int[0];

        public Filter copy() {
            Filter f = new Filter();
            f.list = list;
            f.query = query;
            f.tag = tag;
            f.from = from;
            f.to = to;
            f.sort = sort;
            f.coldDays = coldDays;
            f.accounts = accounts.clone();
            return f;
        }
    }

    private static String where(Filter f, List<String> a, long now) {
        StringBuilder w = new StringBuilder("1=1");
        if (f.accounts.length > 0) {
            w.append(" AND acc IN (");
            for (int i = 0; i < f.accounts.length; i++) {
                w.append(i == 0 ? "" : ",").append(f.accounts[i]);
            }
            w.append(")");
        }
        if (f.list != L_BLOCKED) {
            w.append(" AND (flags & ").append(F_BLOCKED).append(") = 0");
        }
        switch (f.list) {
            case L_PENDING:
                w.append(" AND ").append(pendingSql(now));
                break;
            case L_OLD:
                w.append(" AND (flags & ").append(F_OLD).append(") != 0");
                break;
            case L_COLD:
                w.append(" AND last_ts > 0 AND last_ts < ?");
                a.add(String.valueOf(now - f.coldDays * 86_400_000L));
                w.append(" AND (flags & ").append(F_REFUSED | F_EXCLUDED).append(") = 0");
                break;
            case L_PAYPENDING:
                w.append(" AND (flags & ").append(F_PAYPENDING).append(") != 0 AND (flags & ").append(F_PURCHASED).append(") = 0");
                break;
            case L_COMPLAINTS:
                w.append(" AND (flags & ").append(F_COMPLAINT).append(") != 0");
                break;
            case L_EXCLUDED:
                w.append(" AND (flags & ").append(F_EXCLUDED).append(") != 0");
                break;
            case L_BLOCKED:
                w.append(" AND (flags & ").append(F_BLOCKED).append(") != 0");
                break;
            case L_HOT:
                w.append(" AND score >= 30");
                break;
            case L_WAITING:
                w.append(" AND ").append(waitingSql(now));
                break;
            case L_PURCHASED:
                w.append(" AND (flags & ").append(F_PURCHASED).append(") != 0");
                break;
            case L_REFUSED:
                w.append(" AND (flags & ").append(F_REFUSED).append(") != 0");
                break;
            case L_FOLLOW_TODAY:
                w.append(" AND follow_day > 0 AND follow_day <= ?");
                a.add(String.valueOf(com.conuse.crm.core.CrmTime.dayKey(now)));
                break;
            default:
                break;
        }
        if (f.query != null && !f.query.trim().isEmpty()) {
            w.append(" AND (name_key LIKE ? OR note LIKE ? OR courses LIKE ?)");
            String q = "%" + f.query.trim().toLowerCase(java.util.Locale.ROOT).replace("%", "") + "%";
            a.add(q);
            a.add(q);
            a.add(q);
        }
        if (f.tag > 0) {
            w.append(" AND EXISTS (SELECT 1 FROM ptag t WHERE t.acc=person.acc AND t.uid=person.uid AND t.tag=?)");
            a.add(String.valueOf(f.tag));
        }
        if (f.from > 0) {
            w.append(" AND last_ts >= ?");
            a.add(String.valueOf(f.from));
        }
        if (f.to > 0) {
            w.append(" AND last_ts < ?");
            a.add(String.valueOf(f.to));
        }
        return w.toString();
    }

    private static String order(Filter f) {
        // complaints always first (red marker), then the chosen order
        String head = "((flags & " + F_COMPLAINT + ") != 0) DESC, ";
        switch (f.sort) {
            case SORT_SCORE:
                return head + "score DESC, last_ts DESC";
            case SORT_NAME:
                return "name_key ASC";
            case SORT_OLDEST:
                return "last_ts ASC";
            default:
                return f.list == L_WAITING ? "last_in ASC" : head + "last_ts DESC";
        }
    }

    /** One page (PAGE rows) starting at {@code offset}. */
    public List<Person> page(Filter f, int offset, long now) {
        List<String> a = new ArrayList<>();
        String sql = "SELECT * FROM person WHERE " + where(f, a, now) + " ORDER BY " + order(f) + ", uid LIMIT " + PAGE + " OFFSET " + offset;
        List<Person> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, a.toArray(new String[0]))) {
            while (c.moveToNext()) {
                out.add(read(c));
            }
        }
        return out;
    }

    public int count(Filter f, long now) {
        List<String> a = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM person WHERE " + where(f, a, now), a.toArray(new String[0]))) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** Keys ("acc:uid") of every row matching the filter (for "select all"); small strings only. */
    public List<long[]> keys(Filter f, long now) {
        List<String> a = new ArrayList<>();
        List<long[]> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT acc, uid FROM person WHERE " + where(f, a, now), a.toArray(new String[0]))) {
            while (c.moveToNext()) {
                out.add(new long[]{c.getInt(0), c.getLong(1)});
            }
        }
        return out;
    }

    public long scalar(String sql, String... a) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, a)) {
            return c.moveToFirst() && !c.isNull(0) ? c.getLong(0) : 0;
        }
    }

    public double scalarD(String sql, String... a) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, a)) {
            return c.moveToFirst() && !c.isNull(0) ? c.getDouble(0) : 0;
        }
    }

    // ------------------------------------------------------------------ tags

    public static final class Tag {
        public long id;
        public String name;
        public boolean builtin;
        public int color;
        public int count;
    }

    public List<Tag> tags(boolean withCounts) {
        List<Tag> out = new ArrayList<>();
        String sql = withCounts
                ? "SELECT t.id, t.name, t.builtin, t.color, (SELECT COUNT(*) FROM ptag p JOIN person q ON q.acc=p.acc AND q.uid=p.uid"
                + " WHERE p.tag=t.id AND (q.flags & " + F_BLOCKED + ")=0) FROM tag t ORDER BY t.builtin DESC, t.id"
                : "SELECT id, name, builtin, color, 0 FROM tag ORDER BY builtin DESC, id";
        try (Cursor c = getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                Tag t = new Tag();
                t.id = c.getLong(0);
                t.name = c.getString(1);
                t.builtin = c.getInt(2) == 1;
                t.color = c.getInt(3);
                t.count = c.getInt(4);
                out.add(t);
            }
        }
        return out;
    }

    public long addTag(String name, int color) {
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        v.put("color", color);
        return getWritableDatabase().insertWithOnConflict("tag", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public void deleteTag(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("ptag", "tag=?", args(id));
        db.delete("tag", "id=? AND builtin=0", args(id));
    }

    public List<Long> tagsOf(int acc, long uid) {
        List<Long> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT tag FROM ptag WHERE acc=? AND uid=?", args(acc, uid))) {
            while (c.moveToNext()) {
                out.add(c.getLong(0));
            }
        }
        return out;
    }

    public void setTag(int acc, long uid, long tag, boolean on, boolean byAi) {
        if (on) {
            ContentValues v = new ContentValues();
            v.put("acc", acc);
            v.put("uid", uid);
            v.put("tag", tag);
            v.put("ts", System.currentTimeMillis());
            v.put("by_ai", byAi ? 1 : 0);
            getWritableDatabase().insertWithOnConflict("ptag", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        } else {
            getWritableDatabase().delete("ptag", "acc=? AND uid=? AND tag=?", args(acc, uid, tag));
        }
    }

    // ------------------------------------------------------------------ custom fields

    public List<String[]> fields(int acc, long uid) {
        List<String[]> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT f.id, f.name, IFNULL(p.value,'') FROM field f LEFT JOIN pfield p"
                + " ON p.field=f.id AND p.acc=? AND p.uid=? ORDER BY f.id", args(acc, uid))) {
            while (c.moveToNext()) {
                out.add(new String[]{c.getString(0), c.getString(1), c.getString(2)});
            }
        }
        return out;
    }

    public long addField(String name) {
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        return getWritableDatabase().insertWithOnConflict("field", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public void deleteField(long id) {
        getWritableDatabase().delete("pfield", "field=?", args(id));
        getWritableDatabase().delete("field", "id=?", args(id));
    }

    public void setField(int acc, long uid, long field, String value) {
        if (value == null || value.trim().isEmpty()) {
            getWritableDatabase().delete("pfield", "acc=? AND uid=? AND field=?", args(acc, uid, field));
            return;
        }
        ContentValues v = new ContentValues();
        v.put("acc", acc);
        v.put("uid", uid);
        v.put("field", field);
        v.put("value", value.trim());
        getWritableDatabase().insertWithOnConflict("pfield", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    // ------------------------------------------------------------------ purchases

    public static final class Purchase {
        public long id, ts;
        public int acc;
        public long uid;
        public String course = "";
        public double amount;
    }

    public void addPurchase(int acc, long uid, String course, double amount, long ts) {
        ContentValues v = new ContentValues();
        v.put("acc", acc);
        v.put("uid", uid);
        v.put("course", course);
        v.put("amount", amount);
        v.put("ts", ts);
        getWritableDatabase().insert("purchase", null, v);
    }

    public List<Purchase> purchases(int acc, long uid) {
        List<Purchase> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, course, amount, ts FROM purchase WHERE acc=? AND uid=? ORDER BY ts DESC", args(acc, uid))) {
            while (c.moveToNext()) {
                Purchase p = new Purchase();
                p.id = c.getLong(0);
                p.acc = acc;
                p.uid = uid;
                p.course = c.getString(1);
                p.amount = c.getDouble(2);
                p.ts = c.getLong(3);
                out.add(p);
            }
        }
        return out;
    }

    public void deletePurchase(long id) {
        getWritableDatabase().delete("purchase", "id=?", args(id));
    }

    // ------------------------------------------------------------------ outbox

    public static final class Out {
        public long id;
        public int acc;
        public long uid;
        public int kind, stage, status;
        public long camp, due, sent;
        public String text = "", err = "";
        public boolean ai, replied;
        /** Telegram's id of the sent message (0 = not confirmed). */
        public int msgId;
        /** Failed pre-send checks (bulk items). */
        public int tries;
    }

    static Out readOut(Cursor c) {
        Out o = new Out();
        o.id = l(c, "id");
        o.acc = (int) l(c, "acc");
        o.uid = l(c, "uid");
        o.kind = (int) l(c, "kind");
        o.stage = (int) l(c, "stage");
        o.status = (int) l(c, "status");
        o.camp = l(c, "camp");
        o.due = l(c, "due");
        o.sent = l(c, "sent");
        o.text = s(c, "text");
        o.err = s(c, "err");
        o.ai = l(c, "ai") == 1;
        o.replied = l(c, "replied") == 1;
        o.msgId = (int) l(c, "msg_id");
        o.tries = (int) l(c, "tries");
        return o;
    }

    public long addOut(Out o) {
        ContentValues v = new ContentValues();
        v.put("acc", o.acc);
        v.put("uid", o.uid);
        v.put("kind", o.kind);
        v.put("stage", o.stage);
        v.put("camp", o.camp);
        v.put("text", o.text);
        v.put("ai", o.ai ? 1 : 0);
        v.put("due", o.due);
        v.put("status", o.status);
        v.put("sent", o.sent);
        v.put("msg_id", o.msgId);
        if (o.err != null && !o.err.isEmpty()) {
            v.put("err", o.err);
        }
        return getWritableDatabase().insert("outbox", null, v);
    }

    public void setOutStatus(long id, int status, long sent, String err) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        v.put("sent", sent);
        v.put("err", err);
        getWritableDatabase().update("outbox", v, "id=?", args(id));
    }

    public void setOutMsgId(long id, int msgId) {
        ContentValues v = new ContentValues();
        v.put("msg_id", msgId);
        getWritableDatabase().update("outbox", v, "id=?", args(id));
    }

    public Out out(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM outbox WHERE id=?", args(id))) {
            return c.moveToFirst() ? readOut(c) : null;
        }
    }

    /** A queued bulk item whose check failed: try again later. */
    public void retryOut(long id, long due, int tries, String err) {
        ContentValues v = new ContentValues();
        v.put("due", due);
        v.put("tries", tries);
        v.put("err", err);
        getWritableDatabase().update("outbox", v, "id=?", args(id));
    }

    /** Messages Conuse itself sent to this person (to tell them apart from the owner's own messages). */
    public List<com.conuse.crm.core.FreshCheck.OurSend> ourSends(int acc, long uid) {
        List<com.conuse.crm.core.FreshCheck.OurSend> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT msg_id, sent, text FROM outbox WHERE acc=? AND uid=? AND status=" + S_SENT
                + " AND kind IN (" + K_REMINDER + "," + K_BULK + "," + K_WELCOME + "," + K_BUSY + ") ORDER BY sent DESC LIMIT 30", args(acc, uid))) {
            while (c.moveToNext()) {
                out.add(new com.conuse.crm.core.FreshCheck.OurSend(c.getInt(0), c.getLong(1), c.isNull(2) ? "" : c.getString(2)));
            }
        }
        return out;
    }

    /** One reminder or bulk message that could not be sent, for the Today panel. */
    public static final class Failure {
        public long id, at;
        public String name = "", err = "";
        public int kind;
    }

    public List<Failure> failuresSince(long since, int limit) {
        List<Failure> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT o.id, o.sent, o.kind, IFNULL(o.err,''), IFNULL(p.name,'') FROM outbox o"
                + " LEFT JOIN person p ON p.acc=o.acc AND p.uid=o.uid WHERE o.status=" + S_FAILED + " AND o.kind IN (" + K_REMINDER + "," + K_BULK
                + ") AND o.sent>? ORDER BY o.sent DESC LIMIT " + limit, new String[]{String.valueOf(since)})) {
            while (c.moveToNext()) {
                Failure f = new Failure();
                f.id = c.getLong(0);
                f.at = c.getLong(1);
                f.kind = c.getInt(2);
                f.err = c.getString(3);
                f.name = c.getString(4);
                out.add(f);
            }
        }
        return out;
    }

    /** Earliest queued bulk item (bulk is stored; reminders are worked out from the person rows). */
    public Out nextQueuedBulk() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM outbox WHERE status=" + S_QUEUED + " AND kind=" + K_BULK
                + " ORDER BY due, id LIMIT 1", null)) {
            return c.moveToFirst() ? readOut(c) : null;
        }
    }

    public int sentSince(long since) {
        return (int) scalar("SELECT COUNT(*) FROM outbox WHERE status=" + S_SENT + " AND kind IN (" + K_REMINDER + "," + K_BULK + ") AND sent>=?",
                String.valueOf(since));
    }

    public long lastSentAt() {
        return scalar("SELECT MAX(sent) FROM outbox WHERE status=" + S_SENT + " AND kind IN (" + K_REMINDER + "," + K_BULK + ")");
    }

    public List<Out> outFor(int acc, long uid, int limit) {
        List<Out> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM outbox WHERE acc=? AND uid=? ORDER BY CASE WHEN sent>0 THEN sent ELSE due END DESC LIMIT " + limit,
                args(acc, uid))) {
            while (c.moveToNext()) {
                out.add(readOut(c));
            }
        }
        return out;
    }

    /** Marks the person's last sent reminder/bulk as answered (reminder statistics). */
    public void markReplied(int acc, long uid) {
        getWritableDatabase().execSQL("UPDATE outbox SET replied=1 WHERE id = (SELECT id FROM outbox WHERE acc=? AND uid=? AND status="
                + S_SENT + " AND kind IN (" + K_REMINDER + "," + K_BULK + ") ORDER BY sent DESC LIMIT 1) AND replied=0", new Object[]{acc, uid});
    }

    // ------------------------------------------------------------------ campaigns

    public static final class Camp {
        public long id, created, start;
        public String name = "", text = "";
        public int status, total, sent, queued, skipped, replied;
    }

    public static final int C_ACTIVE = 0, C_PAUSED = 1, C_DONE = 2, C_CANCELLED = 3;

    public long addCamp(String name, String text, long start, List<long[]> people) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("name", name);
            v.put("text", text);
            v.put("created", System.currentTimeMillis());
            v.put("start", start);
            v.put("total", people.size());
            long id = db.insert("camp", null, v);
            for (long[] p : people) {
                Out o = new Out();
                o.acc = (int) p[0];
                o.uid = p[1];
                o.kind = K_BULK;
                o.camp = id;
                o.text = text;
                o.due = start;
                addOut(o);
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    public List<Camp> camps() {
        List<Camp> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT c.id, c.name, c.text, c.created, c.start, c.status, c.total,"
                + " (SELECT COUNT(*) FROM outbox o WHERE o.camp=c.id AND o.status=" + S_SENT + "),"
                + " (SELECT COUNT(*) FROM outbox o WHERE o.camp=c.id AND o.status=" + S_QUEUED + "),"
                + " (SELECT COUNT(*) FROM outbox o WHERE o.camp=c.id AND o.status IN (" + S_SKIPPED + "," + S_FAILED + ")),"
                + " (SELECT COUNT(*) FROM outbox o WHERE o.camp=c.id AND o.replied=1)"
                + " FROM camp c ORDER BY c.id DESC LIMIT 50", null)) {
            while (c.moveToNext()) {
                Camp k = new Camp();
                k.id = c.getLong(0);
                k.name = c.getString(1);
                k.text = c.getString(2);
                k.created = c.getLong(3);
                k.start = c.getLong(4);
                k.status = c.getInt(5);
                k.total = c.getInt(6);
                k.sent = c.getInt(7);
                k.queued = c.getInt(8);
                k.skipped = c.getInt(9);
                k.replied = c.getInt(10);
                out.add(k);
            }
        }
        return out;
    }

    public void setCampStatus(long id, int status) {
        getWritableDatabase().execSQL("UPDATE camp SET status=? WHERE id=?", new Object[]{status, id});
        if (status == C_CANCELLED) {
            getWritableDatabase().execSQL("UPDATE outbox SET status=" + S_SKIPPED + ", err='cancelled' WHERE camp=? AND status=" + S_QUEUED, new Object[]{id});
        }
    }

    /** Takes one person out of a campaign: they will never get that message. */
    public void removeFromCamp(long camp, int acc, long uid) {
        getWritableDatabase().execSQL("UPDATE outbox SET status=" + S_SKIPPED + ", err='removed' WHERE camp=? AND acc=? AND uid=? AND status="
                + S_QUEUED, new Object[]{camp, acc, uid});
    }

    // ------------------------------------------------------------------ promises / follow-ups

    public static final class Promise {
        public long id, ts;
        public int acc, day;
        public long uid;
        public String text = "";
        public boolean mine, done;
    }

    public void addPromise(int acc, long uid, String text, int day, boolean mine, long ts) {
        // one open promise per person and day is enough
        if (scalar("SELECT COUNT(*) FROM promise WHERE acc=? AND uid=? AND day=? AND done=0", args(acc, uid, day)) > 0) {
            return;
        }
        ContentValues v = new ContentValues();
        v.put("acc", acc);
        v.put("uid", uid);
        v.put("text", text);
        v.put("day", day);
        v.put("mine", mine ? 1 : 0);
        v.put("ts", ts);
        getWritableDatabase().insert("promise", null, v);
    }

    public List<Promise> promisesDue(int dayKey) {
        List<Promise> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, acc, uid, text, day, mine, ts FROM promise WHERE done=0 AND day<=? ORDER BY day, ts LIMIT 100",
                args(dayKey))) {
            while (c.moveToNext()) {
                Promise p = new Promise();
                p.id = c.getLong(0);
                p.acc = c.getInt(1);
                p.uid = c.getLong(2);
                p.text = c.getString(3);
                p.day = c.getInt(4);
                p.mine = c.getInt(5) == 1;
                p.ts = c.getLong(6);
                out.add(p);
            }
        }
        return out;
    }

    public void promiseDone(long id) {
        getWritableDatabase().execSQL("UPDATE promise SET done=1 WHERE id=?", new Object[]{id});
    }

    // ------------------------------------------------------------------ daily card

    public String card(int day) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT json FROM card WHERE day=?", args(day))) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }

    /** Keeps only today's card: yesterday's is removed when today's is written. */
    public void putCard(int day, String json) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("card", "day<>?", args(day));
        ContentValues v = new ContentValues();
        v.put("day", day);
        v.put("json", json);
        db.insertWithOnConflict("card", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }
}

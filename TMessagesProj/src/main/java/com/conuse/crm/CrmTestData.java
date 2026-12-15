/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;

import org.telegram.messenger.BuildVars;

import java.util.Random;

/**
 * Test builds only: fake customers to check that lists stay smooth with thousands of rows. Fake
 * people sit in account slot -1, which is never a real account, so nothing is ever sent to them
 * and they never show up for a real account's reminders.
 */
public final class CrmTestData {

    public static final int FAKE_ACC = -1;

    private static final String[] FIRST = {"Rahul", "Priya", "Amit", "Sneha", "Rohan", "Anjali", "Vikram", "Pooja", "Arjun", "Kavya", "Sourav", "Riya",
            "Arnab", "Tania", "Imran", "Ayesha", "Sanjay", "Neha", "Karan", "Divya"};
    private static final String[] LAST = {"Sharma", "Verma", "Gupta", "Das", "Roy", "Khan", "Patel", "Singh", "Iyer", "Banerjee", "Mukherjee", "Ghosh"};
    private static final String[] TEXTS = {"What is the price of the course?", "Ok, I will pay tomorrow", "Thanks", "Send me the demo please",
            "kitna fees hai?", "দাম কত?", "Is there a discount?", "I'll think about it", "Course kab start hoga?", "Payment done"};

    private CrmTestData() {
    }

    public static void addFakes(int n) {
        if (!BuildVars.DEBUG_VERSION) {
            return;
        }
        Crm.IO.execute(() -> {
            SQLiteDatabase db = CrmDb.get().getWritableDatabase();
            Random r = new Random(42);
            long now = System.currentTimeMillis();
            db.beginTransaction();
            try {
                for (int i = 0; i < n; i++) {
                    String first = FIRST[r.nextInt(FIRST.length)];
                    String name = first + " " + LAST[r.nextInt(LAST.length)];
                    long last = now - (long) (r.nextDouble() * 400 * 86_400_000L);
                    ContentValues v = new ContentValues();
                    v.put("acc", FAKE_ACC);
                    v.put("uid", 9_000_000_000L + i);
                    v.put("name", name);
                    v.put("first", first);
                    v.put("uname", "");
                    v.put("name_key", CrmDb.key(name, ""));
                    v.put("first_ts", last - (long) (r.nextDouble() * 60 * 86_400_000L));
                    v.put("last_ts", last);
                    int dir = r.nextBoolean() ? 1 : 2;
                    v.put("last_dir", dir);
                    v.put(dir == 1 ? "last_in" : "last_out", last);
                    v.put("last_text", TEXTS[r.nextInt(TEXTS.length)]);
                    v.put("msgs", 1 + r.nextInt(200));
                    v.put("ins", r.nextInt(80));
                    v.put("score", r.nextInt(90));
                    int flags = CrmDb.F_OLD | CrmDb.F_SCANNED;
                    if (r.nextInt(20) == 0) {
                        flags |= CrmDb.F_PAYPENDING;
                    }
                    if (r.nextInt(50) == 0) {
                        flags |= CrmDb.F_COMPLAINT;
                    }
                    v.put("flags", flags);
                    v.put("added", now);
                    db.insertWithOnConflict("person", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            CrmUi.changed();
        });
    }

    /** First uid of the sender test; the first of the four always fails its check. */
    public static final long DUE_TEST_UID = 9_100_000_001L;

    /**
     * Sender test (test builds only): four fake customers whose first reminder is due now; the first
     * one's pre-send check always fails. Dry run: the real alarm, pacing and retry code runs, nothing
     * reaches Telegram. Watch with {@code adb logcat -s ConuseCrm}.
     */
    public static void addDueTest() {
        if (!BuildVars.DEBUG_VERSION) {
            return;
        }
        Crm.IO.execute(() -> {
            SQLiteDatabase db = CrmDb.get().getWritableDatabase();
            long now = System.currentTimeMillis();
            int[] offsets = CrmPrefs.reminderOffsets();
            long anchor = now - (offsets.length > 0 ? offsets[0] : 2) * CrmPrefs.reminderUnitMs() - 1000;
            String[] names = {"Test due A (fails)", "Test due B", "Test due C", "Test due D"};
            for (int i = 0; i < names.length; i++) {
                ContentValues v = new ContentValues();
                v.put("acc", FAKE_ACC);
                v.put("uid", DUE_TEST_UID + i);
                v.put("name", names[i]);
                v.put("first", names[i]);
                v.put("uname", "");
                v.put("name_key", CrmDb.key(names[i], ""));
                v.put("first_ts", anchor);
                v.put("last_ts", anchor);
                v.put("last_out", anchor);
                v.put("last_dir", 2);
                v.put("rem_anchor", anchor);
                v.put("rem_stage", 0);
                v.put("added", now);
                db.insertWithOnConflict("person", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            }
            CrmPrefs.p().edit().putBoolean("test_dry", true).putLong("test_fail_uid", DUE_TEST_UID).apply();
            CrmUi.changed();
            CrmSender.log("due test: 4 reminders due now, uid " + DUE_TEST_UID + " fails");
            CrmSender.reschedule();
        });
    }

    public static void removeFakes() {
        Crm.IO.execute(() -> {
            SQLiteDatabase db = CrmDb.get().getWritableDatabase();
            for (String t : new String[]{"person", "ptag", "pfield", "purchase", "outbox", "promise"}) {
                db.delete(t, "acc=?", new String[]{String.valueOf(FAKE_ACC)});
            }
            CrmPrefs.p().edit().remove("test_dry").remove("test_fail_uid").apply();
            CrmUi.changed();
            CrmSender.reschedule();
        });
    }
}

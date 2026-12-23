/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The CRM part of the Conuse backup file ("crm"): every CRM table as rows of values (tags,
 * notes, custom fields, purchases/earnings, reminder history, campaigns, promises). The settings
 * (prefs conuse_crm) travel in the normal prefs section. Restore replaces the CRM data.
 */
public final class CrmBackup {

    static final String[] TABLES = {"person", "tag", "ptag", "field", "pfield", "purchase", "outbox", "camp", "promise"};

    private CrmBackup() {
    }

    public static final class Counts {
        public int people, purchases, tags;
    }

    /** Called on the backup thread. */
    public static JSONObject export(Counts counts) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("v", 1);
        SQLiteDatabase db = CrmDb.get().getReadableDatabase();
        for (String t : TABLES) {
            JSONArray rows = new JSONArray();
            try (Cursor c = db.rawQuery("SELECT * FROM " + t, null)) {
                String[] cols = c.getColumnNames();
                while (c.moveToNext()) {
                    JSONArray r = new JSONArray();
                    for (int i = 0; i < cols.length; i++) {
                        switch (c.getType(i)) {
                            case Cursor.FIELD_TYPE_NULL:
                                r.put(JSONObject.NULL);
                                break;
                            case Cursor.FIELD_TYPE_INTEGER:
                                r.put(c.getLong(i));
                                break;
                            case Cursor.FIELD_TYPE_FLOAT:
                                r.put(c.getDouble(i));
                                break;
                            default:
                                r.put(c.getString(i));
                                break;
                        }
                    }
                    rows.put(r);
                }
                root.put(t, new JSONObject().put("cols", new JSONArray(cols)).put("rows", rows));
                if (counts != null) {
                    if ("person".equals(t)) {
                        counts.people = rows.length();
                    } else if ("purchase".equals(t)) {
                        counts.purchases = rows.length();
                    } else if ("tag".equals(t)) {
                        counts.tags = rows.length();
                    }
                }
            }
        }
        return root;
    }

    public static Counts describe(JSONObject crm) {
        Counts c = new Counts();
        if (crm == null) {
            return c;
        }
        c.people = rows(crm, "person");
        c.purchases = rows(crm, "purchase");
        c.tags = rows(crm, "tag");
        return c;
    }

    private static int rows(JSONObject crm, String t) {
        JSONObject o = crm.optJSONObject(t);
        JSONArray r = o == null ? null : o.optJSONArray("rows");
        return r == null ? 0 : r.length();
    }

    /** Replaces the CRM data with the backup's. Unknown columns are skipped (older/newer backups). */
    public static void restore(JSONObject crm) {
        if (crm == null) {
            return;
        }
        SQLiteDatabase db = CrmDb.get().getWritableDatabase();
        db.beginTransaction();
        try {
            for (String t : TABLES) {
                JSONObject o = crm.optJSONObject(t);
                if (o == null) {
                    continue;
                }
                java.util.Set<String> have = new java.util.HashSet<>();
                try (Cursor c = db.rawQuery("SELECT * FROM " + t + " LIMIT 0", null)) {
                    for (String n : c.getColumnNames()) {
                        have.add(n);
                    }
                }
                db.delete(t, null, null);
                JSONArray cols = o.optJSONArray("cols");
                JSONArray rows = o.optJSONArray("rows");
                if (cols == null || rows == null) {
                    continue;
                }
                for (int i = 0; i < rows.length(); i++) {
                    JSONArray r = rows.optJSONArray(i);
                    if (r == null) {
                        continue;
                    }
                    ContentValues v = new ContentValues();
                    for (int k = 0; k < cols.length() && k < r.length(); k++) {
                        String col = cols.optString(k);
                        if (!have.contains(col)) {
                            continue;
                        }
                        Object val = r.opt(k);
                        if (val == null || val == JSONObject.NULL) {
                            v.putNull(col);
                        } else if (val instanceof Integer || val instanceof Long) {
                            v.put(col, ((Number) val).longValue());
                        } else if (val instanceof Double || val instanceof Float) {
                            v.put(col, ((Number) val).doubleValue());
                        } else {
                            v.put(col, val.toString());
                        }
                    }
                    db.insertWithOnConflict(t, null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            // what was due between the backup and today must not go out now, all at once
            long now = System.currentTimeMillis();
            int[] days = CrmPrefs.reminderOffsets();
            for (int stage = 0; stage < days.length; stage++) {
                db.execSQL("UPDATE person SET rem_anchor=0, rem_stage=0 WHERE rem_anchor>0 AND rem_stage=" + stage
                        + " AND rem_anchor+" + days[stage] * 86_400_000L + "<" + now);
            }
            db.execSQL("UPDATE outbox SET status=" + CrmDb.S_SKIPPED + ", err='Old backup: its time was already over' WHERE status="
                    + CrmDb.S_QUEUED + " AND due<" + now);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        // a restored "stopped by Telegram" or old alarm time means nothing on this phone now
        CrmPrefs.p().edit().remove("paused").remove("next_send").apply();
        Crm.invalidateAccounts();
        CrmSender.reschedule();
        CrmUi.changed();
    }
}

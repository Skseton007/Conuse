/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.BaseFragment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The whole CRM list as a CSV file (opens in Excel / Google Sheets; UTF-8 with BOM so Hindi and
 * Bangla names show correctly), saved to Download/Conuse and offered to share/open. Rows are
 * written 500 at a time.
 */
public final class CrmExport {

    private CrmExport() {
    }

    public static void export(BaseFragment f) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        android.widget.Toast.makeText(c, "Exporting…", android.widget.Toast.LENGTH_SHORT).show();
        Crm.IO.execute(() -> {
            String name = "Conuse-CRM-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".csv";
            Uri uri = null;
            String error = null;
            int count = 0;
            try {
                OutputStream os;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    v.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
                    v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Conuse");
                    uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) {
                        throw new Exception("Could not create the file");
                    }
                    os = c.getContentResolver().openOutputStream(uri, "w");
                } else {
                    File dir = new File(c.getExternalFilesDir(null), "export");
                    dir.mkdirs();
                    File file = new File(dir, name);
                    os = new FileOutputStream(file);
                    uri = androidx.core.content.FileProvider.getUriForFile(c, ApplicationLoader.getApplicationId() + ".provider", file);
                }
                try (Writer w = new OutputStreamWriter(os, StandardCharsets.UTF_8)) {
                    count = write(w);
                }
            } catch (Throwable e) {
                error = e.getMessage();
            }
            final Uri out = uri;
            final String err = error;
            final int n = count;
            AndroidUtilities.runOnUIThread(() -> {
                Context cur = f.getParentActivity();
                if (cur == null) {
                    return;
                }
                if (err != null || out == null) {
                    com.conuse.crm.ui.CrmDialogs.info(f, "Export failed", err == null ? "Unknown error" : err);
                    return;
                }
                com.conuse.crm.ui.CrmDialogs.confirm(f, "Exported " + n + " people", "Saved to Download/Conuse/" + name + ". Open or share it now?", "Share", false, () -> {
                    Intent s = new Intent(Intent.ACTION_SEND);
                    s.setType("text/csv");
                    s.putExtra(Intent.EXTRA_STREAM, out);
                    s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        cur.startActivity(Intent.createChooser(s, "Share CRM list"));
                    } catch (Throwable ignore) {
                    }
                });
            });
        });
    }

    static String cell(String s) {
        if (s == null) {
            return "";
        }
        String v = s.replace("\r", " ").replace("\n", " ");
        // keep spreadsheet formulas from running
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        if (v.contains(",") || v.contains("\"") || v.contains(";")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static String date(long ts) {
        return ts <= 0 ? "" : new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(ts));
    }

    /** Writes the CSV; returns the number of people. On {@link Crm#IO}. */
    static int write(Writer w) throws java.io.IOException {
        CrmDb db = CrmDb.get();
        Map<Long, String> tagNames = new HashMap<>();
        for (CrmDb.Tag t : db.tags(false)) {
            tagNames.put(t.id, t.name);
        }
        List<String[]> fields = db.fields(0, 0);
        w.write('﻿');
        StringBuilder head = new StringBuilder("Name,Username,Telegram ID,Account,Tags,Status,Note,Courses of interest,Payment pending for,Referred by,"
                + "First conversation,Last message,Last message from,Messages,Hot-lead score,Purchases,Total paid");
        for (String[] fd : fields) {
            head.append(',').append(cell(fd[1]));
        }
        w.write(head.append("\r\n").toString());
        int n = 0;
        for (int off = 0; ; off += 500) {
            List<CrmDb.Person> page = new ArrayList<>();
            try (Cursor c = db.getReadableDatabase().rawQuery("SELECT * FROM person ORDER BY last_ts DESC LIMIT 500 OFFSET " + off, null)) {
                while (c.moveToNext()) {
                    page.add(CrmDb.read(c));
                }
            }
            for (CrmDb.Person p : page) {
                StringBuilder tags = new StringBuilder();
                for (long t : db.tagsOf(p.acc, p.uid)) {
                    String tn = tagNames.get(t);
                    if (tn != null) {
                        tags.append(tags.length() == 0 ? "" : "; ").append(tn);
                    }
                }
                List<String> st = new ArrayList<>();
                if (p.has(CrmDb.F_PURCHASED)) st.add("Purchased");
                if (p.has(CrmDb.F_PAYPENDING) && !p.has(CrmDb.F_PURCHASED)) st.add("Payment pending");
                if (p.has(CrmDb.F_COMPLAINT)) st.add("Complaint");
                if (p.has(CrmDb.F_REFUSED)) st.add("Said no");
                if (p.has(CrmDb.F_EXCLUDED)) st.add("No reminders");
                if (p.has(CrmDb.F_BLOCKED)) st.add("Blocked");
                if (p.replyPending()) st.add("Reply pending");
                StringBuilder buys = new StringBuilder();
                double paid = 0;
                for (CrmDb.Purchase pu : db.purchases(p.acc, p.uid)) {
                    buys.append(buys.length() == 0 ? "" : "; ").append(pu.course).append(" ").append(CrmData.money(pu.amount)).append(" (").append(date(pu.ts).substring(0, 10)).append(")");
                    paid += pu.amount;
                }
                StringBuilder row = new StringBuilder();
                row.append(cell(p.name)).append(',').append(cell(p.uname)).append(',').append(p.uid).append(',').append(p.acc).append(',')
                        .append(cell(tags.toString())).append(',').append(cell(android.text.TextUtils.join("; ", st))).append(',').append(cell(p.note)).append(',')
                        .append(cell(p.courses)).append(',').append(cell(p.payCourse)).append(',').append(cell(p.refName)).append(',')
                        .append(date(p.firstTs)).append(',').append(date(p.lastTs)).append(',').append(p.lastDir == 1 ? "Them" : p.lastDir == 2 ? "Me" : "").append(',')
                        .append(p.msgs).append(',').append(p.score).append(',').append(cell(buys.toString())).append(',').append(paid == 0 ? "" : String.valueOf(paid));
                List<String[]> vals = db.fields(p.acc, p.uid);
                for (String[] v : vals) {
                    row.append(',').append(cell(v[2]));
                }
                w.write(row.append("\r\n").toString());
                n++;
            }
            if (page.size() < 500) {
                break;
            }
        }
        return n;
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Quick replies / templates: text plus an optional photo or file. Saved in prefs
 * {@code conuse_templates}; attached files are copied into the app's private folder
 * ({@code files/conuse/templates}). Included in the backup.
 */
public final class Templates {

    public static final String PREFS = "conuse_templates";

    public static final class Template {
        public long id;
        public String title = "";
        public String text = "";
        /** File name inside the templates folder; empty = no file. */
        public String file = "";
        public String fileName = "";
        public String mime = "";
        public boolean photo;

        public boolean hasFile() {
            return file != null && !file.isEmpty() && fileOf(this).exists();
        }

        public String label() {
            if (title != null && !title.trim().isEmpty()) {
                return title.trim();
            }
            String t = text == null ? "" : text.trim().replace('\n', ' ');
            if (!t.isEmpty()) {
                return t.length() > 40 ? t.substring(0, 40) + "…" : t;
            }
            return fileName == null || fileName.isEmpty() ? "Template" : fileName;
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("title", title).put("text", text).put("file", file)
                    .put("fileName", fileName).put("mime", mime).put("photo", photo);
        }

        static Template fromJson(JSONObject o) {
            Template t = new Template();
            t.id = o.optLong("id");
            t.title = o.optString("title");
            t.text = o.optString("text");
            t.file = o.optString("file");
            t.fileName = o.optString("fileName");
            t.mime = o.optString("mime");
            t.photo = o.optBoolean("photo");
            return t;
        }
    }

    private Templates() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static File folder() {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "conuse/templates");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static File fileOf(Template t) {
        return new File(folder(), t.file);
    }

    public static synchronized List<Template> list() {
        List<Template> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs().getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                out.add(Template.fromJson(a.getJSONObject(i)));
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
        return out;
    }

    public static Template get(long id) {
        for (Template t : list()) {
            if (t.id == id) {
                return t;
            }
        }
        return null;
    }

    private static void saveAll(List<Template> all) {
        JSONArray a = new JSONArray();
        try {
            for (Template t : all) {
                a.put(t.toJson());
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
        prefs().edit().putString("list", a.toString()).apply();
    }

    public static synchronized void save(Template t) {
        List<Template> all = list();
        if (t.id == 0) {
            t.id = System.currentTimeMillis();
            all.add(t);
        } else {
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id == t.id) {
                    all.set(i, t);
                    found = true;
                }
            }
            if (!found) {
                all.add(t);
            }
        }
        saveAll(all);
    }

    public static synchronized void delete(long id) {
        List<Template> all = list();
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id == id) {
                Template t = all.remove(i);
                if (t.file != null && !t.file.isEmpty()) {
                    fileOf(t).delete();
                }
            }
        }
        saveAll(all);
    }

    /** Copies a picked file (content:// uri) into the templates folder and sets it on the template. */
    public static boolean attach(Template t, Uri uri) {
        Context c = ApplicationLoader.applicationContext;
        String name = "file";
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                name = cur.getString(0);
            }
        } catch (Exception ignore) {
        }
        String mime = c.getContentResolver().getType(uri);
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        String stored = System.currentTimeMillis() + "_" + safe;
        File out = new File(folder(), stored);
        try (InputStream in = c.getContentResolver().openInputStream(uri); OutputStream os = new FileOutputStream(out)) {
            if (in == null) {
                return false;
            }
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
            }
        } catch (Exception e) {
            FileLog.e(e);
            out.delete();
            return false;
        }
        t.file = stored;
        t.fileName = name;
        t.mime = mime == null ? "" : mime;
        t.photo = mime != null && mime.startsWith("image/") && !mime.equals("image/gif") && !mime.equals("image/webp");
        return true;
    }

    /** Deletes a template attachment file by its stored filename (no-op if blank). */
    public static void deleteFile(String storedName) {
        if (storedName != null && !storedName.isEmpty()) {
            new File(folder(), storedName).delete();
        }
    }
}

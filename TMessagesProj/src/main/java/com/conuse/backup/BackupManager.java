/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.backup;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import com.conuse.backup.core.BackupCodec;
import com.conuse.schedule.Templates;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

/**
 * One-file backup and restore: Conuse settings, AI instructions, block list, templates (with their
 * files), schedules, browser/YouTube settings and the AI provider list (names only). Never included:
 * Telegram login sessions, AI keys (encrypted or not), chat memory.
 */
public final class BackupManager {

    /** Template files bigger than this in total are left out (the template text stays). */
    private static final long MAX_FILES_BYTES = 25L * 1024 * 1024;

    public static final class Summary {
        public int settingsFiles;
        public int templates;
        public int schedules;
        public int templateFiles;
        public int skippedFiles;
        public JSONArray providers = new JSONArray();
        public String created = "";
        /** Bookmarks, favourites, site switches, extension names (never passwords or history). */
        public com.conuse.browser.data.BrowserBackup.Counts browser = new com.conuse.browser.data.BrowserBackup.Counts();
        public com.conuse.crm.CrmBackup.Counts crm = new com.conuse.crm.CrmBackup.Counts();
    }

    private BackupManager() {
    }

    private static SharedPreferences prefs(String name) {
        return ApplicationLoader.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    public static JSONObject build(Summary summary) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("format", BackupCodec.FORMAT);
        root.put("version", BackupCodec.VERSION);
        root.put("created", System.currentTimeMillis());
        root.put("app", BuildVars.BUILD_VERSION_STRING);
        JSONObject all = new JSONObject();
        for (String name : BackupCodec.INCLUDED) {
            if (!BackupCodec.isIncluded(name)) {
                continue;
            }
            Map<String, ?> values = prefs(name).getAll();
            if (values.isEmpty()) {
                continue;
            }
            all.put(name, BackupCodec.encodePrefs(values));
            summary.settingsFiles++;
        }
        root.put("prefs", all);
        // provider names only (type + label), read from the key list without touching the encrypted keys
        root.put("providers", BackupCodec.providerNames(prefs("conuse_ai_keys").getString("list", "[]")));
        summary.providers = root.getJSONArray("providers");

        JSONObject files = new JSONObject();
        long total = 0;
        for (Templates.Template t : Templates.list()) {
            summary.templates++;
            if (!t.hasFile()) {
                continue;
            }
            File f = Templates.fileOf(t);
            if (total + f.length() > MAX_FILES_BYTES) {
                summary.skippedFiles++;
                continue;
            }
            try {
                files.put(t.file, Base64.encodeToString(readAll(new FileInputStream(f)), Base64.NO_WRAP));
                total += f.length();
                summary.templateFiles++;
            } catch (Exception e) {
                summary.skippedFiles++;
            }
        }
        root.put("templateFiles", files);
        root.put("browser", com.conuse.browser.data.BrowserBackup.export(summary.browser));
        root.put("crm", com.conuse.crm.CrmBackup.export(summary.crm)); // CRM: people, tags, notes, fields, purchases, history
        summary.schedules = com.conuse.schedule.Schedules.list().size();
        return root;
    }

    public static Summary export(Uri uri) throws Exception {
        Summary s = new Summary();
        JSONObject root = build(s);
        try (OutputStream os = ApplicationLoader.applicationContext.getContentResolver().openOutputStream(uri, "wt")) {
            if (os == null) {
                throw new Exception("Can't write the file");
            }
            os.write(root.toString(1).getBytes(StandardCharsets.UTF_8));
        }
        return s;
    }

    public static JSONObject read(Uri uri) throws Exception {
        try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new Exception("Can't open the file");
            }
            JSONObject root = new JSONObject(new String(readAll(in), StandardCharsets.UTF_8));
            BackupCodec.check(root);
            return root;
        }
    }

    public static Summary describe(JSONObject root) {
        Summary s = new Summary();
        JSONObject all = root.optJSONObject("prefs");
        s.settingsFiles = all == null ? 0 : all.length();
        try {
            JSONObject tp = all == null ? null : all.optJSONObject(Templates.PREFS);
            if (tp != null && tp.optJSONObject("list") != null) {
                s.templates = new JSONArray(tp.getJSONObject("list").optString("v", "[]")).length();
            }
            JSONObject sp = all == null ? null : all.optJSONObject(com.conuse.schedule.Schedules.PREFS);
            if (sp != null && sp.optJSONObject("list") != null) {
                s.schedules = new JSONArray(sp.getJSONObject("list").optString("v", "[]")).length();
            }
        } catch (JSONException ignore) {
        }
        JSONObject files = root.optJSONObject("templateFiles");
        s.templateFiles = files == null ? 0 : files.length();
        JSONArray p = root.optJSONArray("providers");
        s.providers = p == null ? new JSONArray() : p;
        long created = root.optLong("created");
        s.created = created == 0 ? "" : java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(created));
        s.browser = com.conuse.browser.data.BrowserBackup.describe(root.optJSONObject("browser"));
        s.crm = com.conuse.crm.CrmBackup.describe(root.optJSONObject("crm"));
        return s;
    }

    /** Writes everything back. Auto-reply is switched off until keys are entered again. */
    public static void restore(JSONObject root) throws JSONException {
        JSONObject all = root.optJSONObject("prefs");
        if (all != null) {
            java.util.Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String name = it.next();
                if (!BackupCodec.isIncluded(name)) {
                    continue;
                }
                Map<String, Object> values = BackupCodec.decodePrefs(all.optJSONObject(name));
                SharedPreferences.Editor e = prefs(name).edit().clear();
                for (Map.Entry<String, Object> v : values.entrySet()) {
                    Object o = v.getValue();
                    if (o instanceof String) {
                        e.putString(v.getKey(), (String) o);
                    } else if (o instanceof Boolean) {
                        e.putBoolean(v.getKey(), (Boolean) o);
                    } else if (o instanceof Integer) {
                        e.putInt(v.getKey(), (Integer) o);
                    } else if (o instanceof Long) {
                        e.putLong(v.getKey(), (Long) o);
                    } else if (o instanceof Float) {
                        e.putFloat(v.getKey(), (Float) o);
                    } else if (o instanceof Set) {
                        @SuppressWarnings("unchecked") Set<String> set = (Set<String>) o;
                        e.putStringSet(v.getKey(), set);
                    }
                }
                if ("conuse_ai".equals(name)) {
                    e.putBoolean("master", false);
                }
                e.commit();
            }
        }
        JSONObject files = root.optJSONObject("templateFiles");
        if (files != null) {
            java.util.Iterator<String> it = files.keys();
            while (it.hasNext()) {
                String name = it.next();
                if (name.contains("/") || name.contains("\\") || name.contains("..")) {
                    continue;
                }
                try (OutputStream os = new FileOutputStream(new File(Templates.folder(), name))) {
                    os.write(Base64.decode(files.optString(name), Base64.NO_WRAP));
                } catch (Exception ignore) {
                }
            }
        }
        // bookmarks and favourites are added to what is already there
        com.conuse.browser.data.BrowserBackup.restore(root.optJSONObject("browser"));
        // CRM data is replaced only when the file has a CRM part (older backups leave it alone)
        if (root.has("crm")) {
            com.conuse.crm.CrmBackup.restore(root.optJSONObject("crm"));
        }
        org.telegram.messenger.AndroidUtilities.runOnUIThread(com.conuse.look.Look::applySaved);
        // schedules keep their booked dates: those sends already sit on Telegram's servers for the same account
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }
}

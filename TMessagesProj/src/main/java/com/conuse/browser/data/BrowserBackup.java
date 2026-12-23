/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.data;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.conuse.browser.core.BookmarkTree;
import com.conuse.browser.engine.gecko.GeckoHost;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.WebExtension;
import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The browser's part of Conuse's backup file: bookmarks (with folders), favourites, per-site switches and
 * the list of installed extensions. Browser settings, search engine and profiles travel as preferences.
 * Never included: passwords, history, cookies, site data.
 */
public final class BrowserBackup {

    private static final String PREFS = "conuse_browser_ext";
    private static final String INSTALLED = "installed";
    private static final String FROM_BACKUP = "from_backup";

    public static final class Counts {
        public int bookmarks, favourites, sites, extensions;
    }

    private BrowserBackup() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- extensions: only names and where to get them; Gecko keeps the extensions themselves ----

    /** Called whenever the installed list is read, so a backup can name them. */
    public static void rememberExtensions(List<WebExtension> all) {
        if (all == null) return;
        JSONArray a = new JSONArray();
        for (WebExtension e : all) {
            if (GeckoHost.HELPER_ID.equals(e.id) || GeckoHost.UBLOCK_ID.equals(e.id)) continue;
            try {
                String url = e.metaData.amoListingUrl != null ? e.metaData.amoListingUrl : e.metaData.homepageUrl;
                a.put(new JSONObject().put("id", e.id).put("name", String.valueOf(e.metaData.name)).put("url", url == null ? "" : url));
            } catch (JSONException ignore) {
            }
        }
        prefs().edit().putString(INSTALLED, a.toString()).apply();
    }

    public static final class Missing {
        public String id, name, url;
    }

    /** Extensions named in a restored backup that are not installed here. */
    public static List<Missing> missingExtensions(List<WebExtension> installed) {
        Set<String> have = new HashSet<>();
        if (installed != null) {
            for (WebExtension e : installed) have.add(e.id);
        }
        List<Missing> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs().getString(FROM_BACKUP, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (have.contains(o.optString("id"))) continue;
                Missing m = new Missing();
                m.id = o.optString("id");
                m.name = o.optString("name", m.id);
                m.url = o.optString("url");
                if (m.url.isEmpty()) m.url = "https://addons.mozilla.org/android/addon/" + m.id + "/";
                out.add(m);
            }
        } catch (JSONException ignore) {
        }
        return out;
    }

    public static void forgetMissing() {
        prefs().edit().remove(FROM_BACKUP).apply();
    }

    // ---- export ----

    private static SQLiteDatabase db() {
        return BrowserDb.get().getWritableDatabase();
    }

    public static JSONObject export(Counts counts) throws JSONException {
        JSONObject out = new JSONObject();
        JSONArray bookmarks = new JSONArray();
        try (Cursor c = db().rawQuery("SELECT id, profile, parent, folder, title, url, pos, time FROM bookmarks", null)) {
            while (c.moveToNext()) {
                bookmarks.put(new JSONObject().put("id", c.getLong(0)).put("profile", c.getString(1)).put("parent", c.getLong(2))
                        .put("folder", c.getInt(3) != 0).put("title", str(c, 4)).put("url", str(c, 5)).put("pos", c.getInt(6)).put("time", c.getLong(7)));
                if (c.getInt(3) == 0) counts.bookmarks++;
            }
        }
        out.put("bookmarks", bookmarks);
        JSONArray favourites = new JSONArray();
        try (Cursor c = db().rawQuery("SELECT profile, url, title, pos FROM favourites ORDER BY pos", null)) {
            while (c.moveToNext()) {
                // site icons are fetched again; they would only make the file big
                favourites.put(new JSONObject().put("profile", c.getString(0)).put("url", str(c, 1)).put("title", str(c, 2)).put("pos", c.getInt(3)));
                counts.favourites++;
            }
        }
        out.put("favourites", favourites);
        JSONArray sites = new JSONArray();
        try (Cursor c = db().rawQuery("SELECT profile, host, desktop, shield_off FROM sites", null)) {
            while (c.moveToNext()) {
                sites.put(new JSONObject().put("profile", c.getString(0)).put("host", c.getString(1))
                        .put("desktop", c.getInt(2) != 0).put("shield_off", c.getInt(3) != 0));
                counts.sites++;
            }
        }
        out.put("sites", sites);
        JSONArray ext = new JSONArray(prefs().getString(INSTALLED, "[]"));
        counts.extensions = ext.length();
        out.put("extensions", ext);
        return out;
    }

    private static String str(Cursor c, int i) {
        return c.isNull(i) ? "" : c.getString(i);
    }

    /** Counts without restoring, for the preview. */
    public static Counts describe(JSONObject in) {
        Counts n = new Counts();
        if (in == null) return n;
        JSONArray b = in.optJSONArray("bookmarks");
        for (int i = 0; b != null && i < b.length(); i++) {
            JSONObject o = b.optJSONObject(i);
            if (o != null && !o.optBoolean("folder")) n.bookmarks++;
        }
        n.favourites = len(in.optJSONArray("favourites"));
        n.sites = len(in.optJSONArray("sites"));
        n.extensions = len(in.optJSONArray("extensions"));
        return n;
    }

    private static int len(JSONArray a) {
        return a == null ? 0 : a.length();
    }

    // ---- restore: adds to what is there, never deletes, skips what already exists ----

    private static final class Saved extends BookmarkTree.Node {
        final JSONObject o;

        Saved(JSONObject o) {
            super(o.optLong("id"), o.optLong("parent"));
            this.o = o;
        }
    }

    public static Counts restore(JSONObject in) {
        Counts n = new Counts();
        if (in == null) return n;
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            restoreBookmarks(db, in.optJSONArray("bookmarks"), n);
            restoreFavourites(db, in.optJSONArray("favourites"), n);
            JSONArray sites = in.optJSONArray("sites");
            for (int i = 0; sites != null && i < sites.length(); i++) {
                JSONObject o = sites.optJSONObject(i);
                if (o == null || o.optString("host").isEmpty()) continue;
                ContentValues v = new ContentValues();
                v.put("profile", o.optString("profile", Profiles.DEFAULT));
                v.put("host", o.optString("host"));
                v.put("desktop", o.optBoolean("desktop") ? 1 : 0);
                v.put("shield_off", o.optBoolean("shield_off") ? 1 : 0);
                db.insertWithOnConflict("sites", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                n.sites++;
            }
            db.setTransactionSuccessful();
            BrowserDb.get().forgetSiteCache();
        } finally {
            db.endTransaction();
        }
        JSONArray ext = in.optJSONArray("extensions");
        if (ext != null) {
            prefs().edit().putString(FROM_BACKUP, ext.toString()).apply();
            n.extensions = ext.length();
        }
        return n;
    }

    private static void restoreBookmarks(SQLiteDatabase db, JSONArray a, Counts n) {
        if (a == null) return;
        List<Saved> all = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) all.add(new Saved(o));
        }
        Set<Long> top = new HashSet<>();
        Map<Long, Long> newId = new HashMap<>();
        for (Saved s : BookmarkTree.parentsFirst(all, top)) {
            JSONObject o = s.o;
            String profile = o.optString("profile", Profiles.DEFAULT);
            long parent = s.parent == 0 || top.contains(s.id) ? 0 : newId.getOrDefault(s.parent, 0L);
            boolean folder = o.optBoolean("folder");
            String title = o.optString("title");
            String url = o.optString("url");
            long existing;
            if (folder) {
                // a folder of the same name in the same place is reused, so restoring twice adds nothing
                try (Cursor c = db.rawQuery("SELECT id FROM bookmarks WHERE profile=? AND folder=1 AND parent=? AND title=? LIMIT 1",
                        new String[]{profile, String.valueOf(parent), title})) {
                    existing = c.moveToFirst() ? c.getLong(0) : 0;
                }
            } else {
                if (!url.startsWith("http") && !url.startsWith("about:")) continue;
                try (Cursor c = db.rawQuery("SELECT id FROM bookmarks WHERE profile=? AND folder=0 AND url=? LIMIT 1", new String[]{profile, url})) {
                    existing = c.moveToFirst() ? c.getLong(0) : 0;
                }
            }
            if (existing != 0) {
                newId.put(s.id, existing);
                continue;
            }
            ContentValues v = new ContentValues();
            v.put("profile", profile);
            v.put("parent", parent);
            v.put("folder", folder ? 1 : 0);
            v.put("title", title);
            v.put("url", folder ? null : url);
            v.put("pos", o.optInt("pos"));
            v.put("time", o.optLong("time", System.currentTimeMillis()));
            newId.put(s.id, db.insert("bookmarks", null, v));
            if (!folder) n.bookmarks++;
        }
    }

    private static void restoreFavourites(SQLiteDatabase db, JSONArray a, Counts n) {
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String profile = o.optString("profile", Profiles.DEFAULT);
            String url = o.optString("url");
            if (!url.startsWith("http")) continue;
            try (Cursor c = db.rawQuery("SELECT 1 FROM favourites WHERE profile=? AND url=? LIMIT 1", new String[]{profile, url})) {
                if (c.moveToFirst()) continue;
            }
            ContentValues v = new ContentValues();
            v.put("profile", profile);
            v.put("url", url);
            v.put("title", o.optString("title"));
            v.put("pos", o.optInt("pos"));
            db.insert("favourites", null, v);
            n.favourites++;
        }
    }
}

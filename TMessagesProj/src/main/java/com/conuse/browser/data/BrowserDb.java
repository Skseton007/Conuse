/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.List;

/**
 * The browser's own database (file {@code conuse_browser.db}): history, bookmarks with folders,
 * favourite sites on the new-tab page, per-site settings and saved logins (passwords encrypted by
 * {@link Passwords}). Every row belongs to a profile ({@link Profiles}); incognito tabs never write here.
 * Not part of Android backups (the manifest's backup agent only saves Telegram tokens).
 */
public final class BrowserDb extends SQLiteOpenHelper {

    private static final int VERSION = 1;
    private static BrowserDb instance;

    public static synchronized BrowserDb get() {
        if (instance == null) {
            instance = new BrowserDb(ApplicationLoader.applicationContext);
        }
        return instance;
    }

    private BrowserDb(Context context) {
        super(context, "conuse_browser.db", null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE history (id INTEGER PRIMARY KEY, profile TEXT NOT NULL, url TEXT NOT NULL, title TEXT, time INTEGER, visits INTEGER DEFAULT 1)");
        db.execSQL("CREATE INDEX history_url ON history(profile, url)");
        db.execSQL("CREATE INDEX history_time ON history(profile, time)");
        db.execSQL("CREATE TABLE bookmarks (id INTEGER PRIMARY KEY, profile TEXT NOT NULL, parent INTEGER DEFAULT 0, folder INTEGER DEFAULT 0, title TEXT, url TEXT, pos INTEGER DEFAULT 0, time INTEGER)");
        db.execSQL("CREATE TABLE favourites (id INTEGER PRIMARY KEY, profile TEXT NOT NULL, url TEXT NOT NULL, title TEXT, icon TEXT, pos INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE sites (profile TEXT NOT NULL, host TEXT NOT NULL, desktop INTEGER DEFAULT 0, shield_off INTEGER DEFAULT 0, PRIMARY KEY(profile, host))");
        db.execSQL("CREATE TABLE logins (guid TEXT PRIMARY KEY, profile TEXT NOT NULL, origin TEXT NOT NULL, action_origin TEXT, realm TEXT, username TEXT, password BLOB, time INTEGER, used INTEGER)");
        db.execSQL("CREATE INDEX logins_origin ON logins(profile, origin)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    // ---- shared row types ----

    public static final class Page {
        public long id;
        public String url;
        public String title;
        public long time;
        public boolean folder;
        public long parent;
        public String icon;

        public String label() {
            return title == null || title.isEmpty() ? url : title;
        }
    }

    private static Page page(Cursor c) {
        Page p = new Page();
        p.id = c.getLong(0);
        p.url = c.getString(1);
        p.title = c.getString(2);
        p.time = c.getLong(3);
        return p;
    }

    // ---- history ----

    /** History is written beside the screen's thread: it ran on every page and made scrolling hitch. */
    private static final java.util.concurrent.ExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "conuse-history");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private int sinceTrim = 40;

    private static void write(Runnable r) {
        WRITER.execute(() -> {
            try {
                r.run();
            } catch (Throwable e) {
                org.telegram.messenger.FileLog.e(e);
            }
        });
    }

    public void addHistory(String profile, String url, String title) {
        if (url == null || !url.startsWith("http")) {
            return;
        }
        write(() -> insertHistory(profile, url, title));
    }

    private void insertHistory(String profile, String url, String title) {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        try (Cursor c = db.rawQuery("SELECT id, time FROM history WHERE profile=? ORDER BY time DESC LIMIT 1", new String[]{profile})) {
            // same page twice in a row (reload, title change): update instead of a new row
            if (c.moveToFirst()) {
                try (Cursor same = db.rawQuery("SELECT id FROM history WHERE id=? AND url=?", new String[]{String.valueOf(c.getLong(0)), url})) {
                    if (same.moveToFirst()) {
                        ContentValues v = new ContentValues();
                        if (title != null && !title.isEmpty()) {
                            v.put("title", title);
                        }
                        v.put("time", now);
                        db.update("history", v, "id=?", new String[]{String.valueOf(c.getLong(0))});
                        return;
                    }
                }
            }
        }
        ContentValues v = new ContentValues();
        v.put("profile", profile);
        v.put("url", url);
        v.put("title", title == null ? "" : title);
        v.put("time", now);
        db.insert("history", null, v);
        // keep the table small
        if (++sinceTrim < 50) {
            return;
        }
        sinceTrim = 0;
        db.execSQL("DELETE FROM history WHERE profile=? AND id NOT IN (SELECT id FROM history WHERE profile=? ORDER BY time DESC LIMIT 5000)",
                new Object[]{profile, profile});
    }

    public void setHistoryTitle(String profile, String url, String title) {
        if (title == null || title.isEmpty()) {
            return;
        }
        ContentValues v = new ContentValues();
        v.put("title", title);
        write(() -> getWritableDatabase().update("history", v,
                "id=(SELECT id FROM history WHERE profile=? AND url=? ORDER BY time DESC LIMIT 1)", new String[]{profile, url}));
    }

    public List<Page> history(String profile, String query, int limit) {
        List<Page> out = new ArrayList<>();
        String sql = "SELECT id, url, title, time FROM history WHERE profile=?"
                + (query == null || query.isEmpty() ? "" : " AND (url LIKE ? OR title LIKE ?)")
                + " ORDER BY time DESC LIMIT " + limit;
        String[] args = query == null || query.isEmpty() ? new String[]{profile}
                : new String[]{profile, "%" + query + "%", "%" + query + "%"};
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                out.add(page(c));
            }
        }
        return out;
    }

    /** Latest pages, one row per address (the search box's recent list). */
    public List<Page> recentPages(String profile, int limit) {
        List<Page> out = new ArrayList<>();
        String sql = "SELECT MAX(id) AS id, url, title, MAX(time) AS time FROM history WHERE profile=?"
                + " GROUP BY url ORDER BY time DESC LIMIT " + limit;
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{profile})) {
            while (c.moveToNext()) {
                out.add(page(c));
            }
        }
        return out;
    }

    /** Removes every visit of one address. */
    public void deleteHistoryUrl(String profile, String url) {
        getWritableDatabase().delete("history", "profile=? AND url=?", new String[]{profile, url});
    }

    public void deleteHistory(long id) {
        getWritableDatabase().delete("history", "id=?", new String[]{String.valueOf(id)});
    }

    public void clearHistory(String profile) {
        getWritableDatabase().delete("history", "profile=?", new String[]{profile});
    }

    public void clearAllHistory() {
        getWritableDatabase().delete("history", null, null);
    }

    // ---- bookmarks (folder rows have folder=1, children point at them with parent) ----

    public List<Page> bookmarks(String profile, long parent) {
        List<Page> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, url, title, time, folder, parent FROM bookmarks WHERE profile=? AND parent=? ORDER BY folder DESC, pos, time DESC",
                new String[]{profile, String.valueOf(parent)})) {
            while (c.moveToNext()) {
                Page p = page(c);
                p.folder = c.getInt(4) == 1;
                p.parent = c.getLong(5);
                out.add(p);
            }
        }
        return out;
    }

    public List<Page> allBookmarks(String profile) {
        List<Page> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, url, title, time, folder, parent FROM bookmarks WHERE profile=? ORDER BY parent, folder DESC, pos", new String[]{profile})) {
            while (c.moveToNext()) {
                Page p = page(c);
                p.folder = c.getInt(4) == 1;
                p.parent = c.getLong(5);
                out.add(p);
            }
        }
        return out;
    }

    public long findBookmark(String profile, String url) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM bookmarks WHERE profile=? AND folder=0 AND url=? LIMIT 1", new String[]{profile, url})) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    public long addBookmark(String profile, long parent, String title, String url, boolean folder) {
        ContentValues v = new ContentValues();
        v.put("profile", profile);
        v.put("parent", parent);
        v.put("folder", folder ? 1 : 0);
        v.put("title", title);
        v.put("url", url);
        v.put("time", System.currentTimeMillis());
        return getWritableDatabase().insert("bookmarks", null, v);
    }

    public void updateBookmark(long id, String title, String url, long parent) {
        ContentValues v = new ContentValues();
        v.put("title", title);
        if (url != null) {
            v.put("url", url);
        }
        v.put("parent", parent);
        getWritableDatabase().update("bookmarks", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Deletes a bookmark, or a folder with everything inside it. */
    public void deleteBookmark(long id) {
        SQLiteDatabase db = getWritableDatabase();
        List<Long> todo = new ArrayList<>();
        todo.add(id);
        while (!todo.isEmpty()) {
            long cur = todo.remove(todo.size() - 1);
            try (Cursor c = db.rawQuery("SELECT id FROM bookmarks WHERE parent=?", new String[]{String.valueOf(cur)})) {
                while (c.moveToNext()) {
                    todo.add(c.getLong(0));
                }
            }
            db.delete("bookmarks", "id=?", new String[]{String.valueOf(cur)});
        }
    }

    // ---- favourites (new-tab page grid) ----

    public List<Page> favourites(String profile) {
        List<Page> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, url, title, 0, icon FROM favourites WHERE profile=? ORDER BY pos, id", new String[]{profile})) {
            while (c.moveToNext()) {
                Page p = page(c);
                p.icon = c.getString(4);
                out.add(p);
            }
        }
        return out;
    }

    public void addFavourite(String profile, String url, String title, String icon) {
        ContentValues v = new ContentValues();
        v.put("profile", profile);
        v.put("url", url);
        v.put("title", title);
        v.put("icon", icon);
        v.put("pos", favourites(profile).size());
        getWritableDatabase().insert("favourites", null, v);
    }

    public void updateFavourite(long id, String url, String title) {
        ContentValues v = new ContentValues();
        v.put("url", url);
        v.put("title", title);
        getWritableDatabase().update("favourites", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void setFavouriteIcon(String profile, String url, String icon) {
        ContentValues v = new ContentValues();
        v.put("icon", icon);
        getWritableDatabase().update("favourites", v, "profile=? AND url=?", new String[]{profile, url});
    }

    public void deleteFavourite(long id) {
        getWritableDatabase().delete("favourites", "id=?", new String[]{String.valueOf(id)});
    }

    /** Saves a new order: ids in the order they should appear. */
    public void orderFavourites(List<Long> ids) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < ids.size(); i++) {
                ContentValues v = new ContentValues();
                v.put("pos", i);
                db.update("favourites", v, "id=?", new String[]{String.valueOf(ids.get(i))});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---- per-site settings ----

    /** Asked many times while a page loads: answered from memory. */
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.Set<String>> siteCache = new java.util.concurrent.ConcurrentHashMap<>();

    public void forgetSiteCache() {
        siteCache.clear();
    }

    public boolean siteFlag(String profile, String host, String column) {
        String key = column + "|" + profile;
        java.util.Set<String> set = siteCache.get(key);
        if (set == null) {
            set = new java.util.HashSet<>(sitesWith(profile, column));
            siteCache.put(key, set);
        }
        return set.contains(host);
    }

    public void setSiteFlag(String profile, String host, String column, boolean on) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put(column, on ? 1 : 0);
        if (db.update("sites", v, "profile=? AND host=?", new String[]{profile, host}) == 0) {
            v.put("profile", profile);
            v.put("host", host);
            db.insert("sites", null, v);
        }
        siteCache.clear();
    }

    public List<String> sitesWith(String profile, String column) {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT host FROM sites WHERE profile=? AND " + column + "=1 ORDER BY host", new String[]{profile})) {
            while (c.moveToNext()) {
                out.add(c.getString(0));
            }
        }
        return out;
    }

    public void clearSites(String profile) {
        getWritableDatabase().delete("sites", "profile=?", new String[]{profile});
        siteCache.clear();
    }

    /** Removes everything of a deleted profile. */
    public void deleteProfile(String profile) {
        SQLiteDatabase db = getWritableDatabase();
        for (String t : new String[]{"history", "bookmarks", "favourites", "sites", "logins"}) {
            db.delete(t, "profile=?", new String[]{profile});
        }
        siteCache.clear();
    }

    /** One time: copies bookmarks and history of the first browser version (prefs JSON) into the default profile. */
    public static void migrateOldPrefs() {
        if (com.conuse.browser.BrowserStore.bundledInstalled("db_migrated_v1")) {
            return;
        }
        com.conuse.browser.BrowserStore.setBundledInstalled("db_migrated_v1");
        BrowserDb db = get();
        java.util.List<com.conuse.browser.BrowserStore.Entry> old = com.conuse.browser.BrowserStore.bookmarks();
        for (int i = old.size() - 1; i >= 0; i--) {
            com.conuse.browser.BrowserStore.Entry e = old.get(i);
            if (db.findBookmark(Profiles.DEFAULT, e.url) == 0) {
                db.addBookmark(Profiles.DEFAULT, 0, e.title, e.url, false);
            }
        }
        java.util.List<com.conuse.browser.BrowserStore.Entry> hist = com.conuse.browser.BrowserStore.history();
        SQLiteDatabase w = db.getWritableDatabase();
        w.beginTransaction();
        try {
            for (com.conuse.browser.BrowserStore.Entry e : hist) {
                ContentValues v = new ContentValues();
                v.put("profile", Profiles.DEFAULT);
                v.put("url", e.url);
                v.put("title", e.title);
                v.put("time", e.time);
                w.insert("history", null, v);
            }
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
    }
}

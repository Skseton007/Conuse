/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.List;

/**
 * Browser profiles. Each profile has its own cookies and site storage (a separate Gecko context id),
 * history, bookmarks, favourites, per-site settings and logins. Extensions are shared by all profiles
 * (Gecko keeps one extension set per app). Prefs {@code conuse_browser_profiles}.
 */
public final class Profiles {

    public static final String DEFAULT = "default";
    private static final String PREFS = "conuse_browser_profiles";

    public static final class Profile {
        public final String id;
        public final String name;

        Profile(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private Profiles() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<Profile> list() {
        List<Profile> out = new ArrayList<>();
        out.add(new Profile(DEFAULT, "Default"));
        try {
            JSONArray a = new JSONArray(prefs().getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Profile(o.getString("id"), o.getString("name")));
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public static String current() {
        String id = prefs().getString("current", DEFAULT);
        for (Profile p : list()) {
            if (p.id.equals(id)) {
                return id;
            }
        }
        return DEFAULT;
    }

    public static String currentName() {
        String id = current();
        for (Profile p : list()) {
            if (p.id.equals(id)) {
                return p.name;
            }
        }
        return "Default";
    }

    public static void setCurrent(String id) {
        prefs().edit().putString("current", id).apply();
    }

    public static Profile add(String name) {
        String id = "p" + Long.toString(System.currentTimeMillis(), 36);
        try {
            JSONArray a = new JSONArray(prefs().getString("list", "[]"));
            a.put(new JSONObject().put("id", id).put("name", name));
            prefs().edit().putString("list", a.toString()).apply();
        } catch (Exception ignore) {
        }
        return new Profile(id, name);
    }

    public static void rename(String id, String name) {
        try {
            JSONArray a = new JSONArray(prefs().getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                if (a.getJSONObject(i).getString("id").equals(id)) {
                    a.getJSONObject(i).put("name", name);
                }
            }
            prefs().edit().putString("list", a.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    /** Removes a profile's list entry; the caller also clears its data. The default profile stays. */
    public static void remove(String id) {
        if (DEFAULT.equals(id)) {
            return;
        }
        try {
            JSONArray a = new JSONArray(prefs().getString("list", "[]"));
            JSONArray b = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                if (!a.getJSONObject(i).getString("id").equals(id)) {
                    b.put(a.getJSONObject(i));
                }
            }
            prefs().edit().putString("list", b.toString()).apply();
            if (id.equals(prefs().getString("current", DEFAULT))) {
                setCurrent(DEFAULT);
            }
        } catch (Exception ignore) {
        }
        BrowserDb.get().deleteProfile(id);
    }

    /** Gecko cookie/storage context for a profile (null = Gecko's default store for the default profile). */
    public static String contextId(String id) {
        return DEFAULT.equals(id) ? null : "conuse-" + id;
    }
}

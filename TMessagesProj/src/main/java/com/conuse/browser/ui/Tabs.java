/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.content.Context;
import android.graphics.Bitmap;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.engine.BrowserEngine;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The open tabs. They live as long as the app process, so leaving the browser (to Telegram or another
 * app) keeps pages, audio and video running. "Restore previous session" saves normal tabs' URLs.
 */
final class Tabs {

    /** URL of the Conuse new-tab page (shown natively, never loaded by the engine). */
    static final String NEW_TAB = "about:newtab";

    static final class Tab {
        final BrowserEngine engine;
        Bitmap thumb;
        /** Opened by a link from another app: Back on its first page closes it and returns there. */
        boolean external;
        /** Shows the new-tab page instead of the engine. */
        boolean newTabPage;
        /** The tab this one was opened from (link in new tab, extension page): Back on its first page returns there. */
        Tab opener;
        String lastUrl = NEW_TAB;
        String lastTitle = "";
        /** elapsedRealtime when the tab was last shown or busy (update Phase 11: idle sleeping). */
        long lastActive = android.os.SystemClock.elapsedRealtime();
        /** Its sound was on at the last check, and when it went off (0 = never played). */
        boolean wasPlaying;
        long soundEnded;

        Tab(BrowserEngine engine) {
            this.engine = engine;
        }

        String url() {
            return newTabPage ? NEW_TAB : engine.url();
        }

        String title() {
            if (newTabPage) {
                return "New tab";
            }
            String t = engine.title();
            return t == null || t.isEmpty() ? engine.url() : t;
        }

        boolean incognito() {
            return engine.isIncognito();
        }
    }

    static final List<Tab> list = new ArrayList<>();
    static int current = -1;

    private Tabs() {
    }

    static Tab current() {
        return current >= 0 && current < list.size() ? list.get(current) : null;
    }

    static int count(boolean incognito) {
        int n = 0;
        for (Tab t : list) {
            if (t.incognito() == incognito) {
                n++;
            }
        }
        return n;
    }

    static Tab create(Context context, BrowserEngine.TabOptions options, String url) {
        BrowserEngine e = BrowserEngine.EngineFactory.create(context, options);
        e.setPageRules(com.conuse.browser.AdBlocker.get());
        Tab t = new Tab(e);
        if (url == null || url.isEmpty() || NEW_TAB.equals(url)) {
            t.newTabPage = true;
        } else {
            e.loadUrl(url);
        }
        list.add(t);
        return t;
    }

    static void close(Tab t) {
        int i = list.indexOf(t);
        if (i < 0) {
            return;
        }
        list.remove(i);
        for (Tab other : list) {
            if (other.opener == t) other.opener = null;
        }
        t.engine.destroy();
        if (t.thumb != null) {
            t.thumb = null;
        }
        if (current >= list.size()) {
            current = list.size() - 1;
        } else if (i < current) {
            current--;
        }
        saveSession();
    }

    static void closeAll(boolean incognito) {
        for (Tab t : new ArrayList<>(list)) {
            if (t.incognito() == incognito) {
                list.remove(t);
                t.engine.destroy();
            }
        }
        current = list.isEmpty() ? -1 : Math.min(Math.max(current, 0), list.size() - 1);
        saveSession();
    }

    /** Saves normal tabs (only when "Restore previous session" is on). */
    static void saveSession() {
        if (!BrowserStore.restoreSession()) {
            return;
        }
        JSONArray a = new JSONArray();
        for (Tab t : list) {
            if (!t.incognito() && !t.newTabPage) {
                try {
                    a.put(new JSONObject().put("u", t.engine.url()).put("t", t.engine.title()));
                } catch (Exception ignore) {
                }
            }
        }
        BrowserStore.saveSession(a.toString());
    }

    /** A tab from the last session: listed, but its page loads only when it is opened. */
    static void restoreAsleep(BrowserHostActivity host, String url) {
        Tab t = create(host, BrowserEngine.TabOptions.normal(), null);
        t.newTabPage = false;
        t.lastUrl = url;
        t.engine.sleepAt(url);
    }

    static List<String> savedUrls() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(BrowserStore.savedSession());
            for (int i = 0; i < a.length(); i++) {
                String u = a.getJSONObject(i).optString("u");
                if (u.startsWith("http")) {
                    out.add(u);
                }
            }
        } catch (Exception ignore) {
        }
        return out;
    }
}

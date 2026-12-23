/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "New user" tag: a person whose first-ever message to the owner just arrived (no older messages in
 * the chat on Telegram's server). Keeps today's list with what the AI replied to them.
 */
public final class NewUsers {

    private static final String PREFS = "conuse_ai_newusers";
    public static final long TAG_MS = 24L * 3600 * 1000;

    public static final class Entry {
        public int account;
        public long userId;
        public String name = "";
        public long time;
        public String reply = "";
    }

    private static final Set<String> checking = new HashSet<>();
    private static List<Entry> entries;

    private NewUsers() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Set<String> known; // UI thread; read once, not copied for every message

    private static Set<String> known() {
        if (known == null) {
            known = new HashSet<>(prefs().getStringSet("known", new HashSet<>()));
        }
        return known;
    }

    private static synchronized List<Entry> load() {
        if (entries == null) {
            entries = new ArrayList<>();
            try {
                JSONArray arr = new JSONArray(prefs().getString("list", "[]"));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Entry e = new Entry();
                    e.account = o.optInt("acc");
                    e.userId = o.optLong("uid");
                    e.name = o.optString("name");
                    e.time = o.optLong("t");
                    e.reply = o.optString("reply");
                    entries.add(e);
                }
            } catch (Exception ignore) {
            }
        }
        long cutoff = System.currentTimeMillis() - 2 * TAG_MS;
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).time < cutoff) {
                entries.remove(i);
            }
        }
        return entries;
    }

    private static synchronized void save() {
        JSONArray arr = new JSONArray();
        try {
            for (Entry e : load()) {
                arr.put(new JSONObject().put("acc", e.account).put("uid", e.userId).put("name", e.name).put("t", e.time).put("reply", e.reply));
            }
        } catch (Exception ignore) {
        }
        prefs().edit().putString("list", arr.toString()).apply();
    }

    /** The ID now lives in another slot: its people go with it. */
    public static synchronized void onSlotMoved(int from, int to) {
        known = null;
        boolean changed = false;
        for (Entry e : load()) {
            if (e.account == from) {
                e.account = to;
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    private static synchronized Entry find(int account, long userId) {
        for (Entry e : load()) {
            if (e.account == account && e.userId == userId) {
                return e;
            }
        }
        return null;
    }

    /** Shows the tag for 24 h after the first message. */
    public static synchronized boolean hasTag(int account, long userId) {
        Entry e = find(account, userId);
        return e != null && System.currentTimeMillis() - e.time < TAG_MS;
    }

    /** New users whose first message came today. */
    public static synchronized List<Entry> today() {
        List<Entry> out = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long start = c.getTimeInMillis();
        for (Entry e : load()) {
            if (e.account >= com.conuse.accounts.SlotOwners.ASIDE) continue; // that ID is logged out
            if (e.time >= start) {
                out.add(e);
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    /**
     * Called (UI thread) for every incoming private message. The first time a user is seen, asks
     * the server whether the chat has anything older than this message.
     */
    public static void onIncoming(int account, long userId, int messageId) {
        String key = AiSettings.chatKey(account, userId);
        Set<String> known = known();
        if (known.contains(key) || checking.contains(key)) {
            return;
        }
        checking.add(key);
        // a failed check is repeated with the message it was about: the next message always has an older one
        int firstSeen = prefs().getInt("first_" + key, 0);
        int askAbout = firstSeen > 0 ? Math.min(firstSeen, messageId) : messageId;
        TelegramBridge.hasMessagesBefore(account, userId, askAbout, older -> {
            checking.remove(key);
            if (older == null) {
                prefs().edit().putInt("first_" + key, askAbout).apply();
                return; // request failed: try again with the next message
            }
            Set<String> k = known();
            k.add(key);
            prefs().edit().putStringSet("known", new HashSet<>(k)).remove("first_" + key).apply();
            if (!older) {
                Entry e = new Entry();
                e.account = account;
                e.userId = userId;
                TLRPC.User user = MessagesController.getInstance(account).getUser(userId);
                e.name = user == null ? String.valueOf(userId) : UserObject.getUserName(user);
                e.time = System.currentTimeMillis();
                synchronized (NewUsers.class) {
                    load().add(e);
                }
                save();
                NeedsYou.refreshDialogs(account);
                com.conuse.crm.CrmHooks.onFirstTime(account, userId); // CRM: "New" tag
            }
        });
    }

    /** Remembers what the AI said to a new user (shown in "Today's new users"). */
    public static void recordReply(int account, long userId, String reply) {
        Entry e = find(account, userId);
        if (e == null || reply == null || reply.isEmpty()) {
            return;
        }
        synchronized (NewUsers.class) {
            e.reply = e.reply.isEmpty() ? reply : e.reply + "\n—\n" + reply;
            if (e.reply.length() > 2000) {
                e.reply = e.reply.substring(e.reply.length() - 2000);
            }
        }
        save();
    }
}

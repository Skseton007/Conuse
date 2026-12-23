/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.schedule.core.Recurrence;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.TimeZone;

/**
 * Scheduled messages and posts (prefs {@code conuse_schedules}). Every send is booked as a Telegram
 * scheduled message, so it goes out from Telegram's servers even when the phone is off. Repeats keep
 * the next few sends booked and are topped up whenever Conuse runs (app start, the Scheduler screen,
 * and every few hours while it is open).
 */
public final class Schedules {

    public static final String PREFS = "conuse_schedules";
    private static final long TOP_UP_EVERY_MS = 6 * 3600_000L;
    private static boolean timerStarted;

    public static final class Schedule {
        public long id;
        public int account;
        public long dialogId;
        public String chatTitle = "";
        public String text = "";
        public long templateId;
        public long firstAt;
        public Recurrence.Repeat repeat = Recurrence.Repeat.NONE;
        public List<Long> booked = new ArrayList<>();
        public boolean enabled = true;

        JSONObject toJson() throws JSONException {
            JSONArray b = new JSONArray();
            for (long d : booked) {
                b.put(d);
            }
            return new JSONObject().put("id", id).put("account", account).put("dialog", dialogId).put("chat", chatTitle)
                    .put("text", text).put("template", templateId).put("first", firstAt).put("repeat", repeat.name())
                    .put("booked", b).put("enabled", enabled);
        }

        static Schedule fromJson(JSONObject o) {
            Schedule s = new Schedule();
            s.id = o.optLong("id");
            s.account = o.optInt("account");
            s.dialogId = o.optLong("dialog");
            s.chatTitle = o.optString("chat");
            s.text = o.optString("text");
            s.templateId = o.optLong("template");
            s.firstAt = o.optLong("first");
            s.repeat = Recurrence.parse(o.optString("repeat"));
            s.enabled = o.optBoolean("enabled", true);
            JSONArray b = o.optJSONArray("booked");
            if (b != null) {
                for (int i = 0; i < b.length(); i++) {
                    s.booked.add(b.optLong(i));
                }
            }
            return s;
        }

        public long next(long nowSec) {
            return Recurrence.next(firstAt, repeat, nowSec, TimeZone.getDefault());
        }

        public int bookedAhead(long nowSec) {
            int n = 0;
            for (long b : booked) {
                if (b > nowSec) {
                    n++;
                }
            }
            return n;
        }
    }

    private Schedules() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The schedules of the IDs that are logged in here. */
    public static synchronized List<Schedule> list() {
        List<Schedule> out = all();
        out.removeIf(s -> s.account >= com.conuse.accounts.SlotOwners.ASIDE);
        return out;
    }

    /** An ID's schedules follow it to its new slot (or are put aside while it is logged out). */
    public static synchronized void onSlotMoved(int from, int to) {
        List<Schedule> all = all();
        boolean changed = false;
        for (Schedule s : all) {
            if (s.account == from) {
                s.account = to;
                changed = true;
            }
        }
        if (changed) {
            saveAll(all);
        }
    }

    private static List<Schedule> all() {
        List<Schedule> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs().getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                out.add(Schedule.fromJson(a.getJSONObject(i)));
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
        return out;
    }

    private static void saveAll(List<Schedule> all) {
        JSONArray a = new JSONArray();
        try {
            for (Schedule s : all) {
                a.put(s.toJson());
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
        prefs().edit().putString("list", a.toString()).apply();
    }

    public static synchronized void add(Schedule s) {
        List<Schedule> all = all();
        s.id = System.currentTimeMillis();
        all.add(s);
        saveAll(all);
        topUp();
    }

    /** Deletes the schedule and the sends already booked on Telegram for it. */
    public static synchronized void delete(long id) {
        List<Schedule> all = all();
        for (int i = all.size() - 1; i >= 0; i--) {
            Schedule s = all.get(i);
            if (s.id == id) {
                all.remove(i);
                unbook(s);
            }
        }
        saveAll(all);
    }

    /** Books what is missing for every enabled schedule. UI thread. */
    public static synchronized void topUp() {
        long now = System.currentTimeMillis() / 1000L;
        TimeZone tz = TimeZone.getDefault();
        List<Schedule> all = all();
        boolean changed = false;
        for (Schedule s : all) {
            if (!s.enabled || s.account >= com.conuse.accounts.SlotOwners.ASIDE || !UserConfig.getInstance(s.account).isClientActivated()) {
                continue;
            }
            List<Long> dates = Recurrence.toBook(s.firstAt, s.repeat, s.booked, now, tz);
            if (dates.isEmpty()) {
                continue;
            }
            Templates.Template t = s.templateId == 0 ? null : Templates.get(s.templateId);
            boolean anyBooked = false;
            ConnectionsManager.getInstance(s.account).resumeNetworkMaybe(); // the ID may be asleep
            for (long d : dates) {
                String text = t != null && (s.text == null || s.text.isEmpty()) ? t.text : s.text;
                if (Sender.send(s.account, s.dialogId, text, t, (int) d)) {
                    s.booked.add(d);
                    anyBooked = true;
                }
            }
            if (!anyBooked) {
                continue;
            }
            // keep the list short: drop dates older than 30 days but always keep the newest one
            long cutoff = now - 30L * 86400;
            long newest = 0;
            for (long b : s.booked) {
                newest = Math.max(newest, b);
            }
            List<Long> keep = new ArrayList<>();
            for (long b : s.booked) {
                if (b >= cutoff || b == newest) {
                    keep.add(b);
                }
            }
            s.booked = keep;
            changed = true;
        }
        if (changed) {
            saveAll(all);
        }
    }

    /** App start hook: top up now and every few hours while the app runs. */
    public static void onAppStart() {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                topUp();
            } catch (Exception e) {
                FileLog.e(e);
            }
        }, 15_000);
        if (!timerStarted) {
            timerStarted = true;
            schedulePeriodic();
        }
    }

    private static void schedulePeriodic() {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                topUp();
            } catch (Exception e) {
                FileLog.e(e);
            }
            schedulePeriodic();
        }, TOP_UP_EVERY_MS);
    }

    private static String plain(String s) {
        return s == null ? "" : s.replaceAll("[*_`~|\\s]+", ""); // Telegram drops formatting marks and outer spaces
    }

    private static void unbook(Schedule s) {
        long now = System.currentTimeMillis() / 1000L;
        HashSet<Integer> dates = new HashSet<>();
        for (long b : s.booked) {
            if (b > now) {
                dates.add((int) b);
            }
        }
        if (dates.isEmpty() || !UserConfig.getInstance(s.account).isClientActivated()) {
            return;
        }
        Templates.Template t = s.templateId == 0 ? null : Templates.get(s.templateId);
        final String text = t != null && (s.text == null || s.text.isEmpty()) ? t.text : s.text;
        MessagesController mc = MessagesController.getInstance(s.account);
        TLRPC.TL_messages_getScheduledHistory req = new TLRPC.TL_messages_getScheduledHistory();
        req.peer = mc.getInputPeer(s.dialogId);
        ConnectionsManager.getInstance(s.account).sendRequest(req, (response, error) -> {
            if (!(response instanceof TLRPC.messages_Messages)) {
                return;
            }
            // one message per date, and the one with this schedule's text: another schedule (or a message the
            // owner planned by hand) may be booked for the same minute
            ArrayList<Integer> ids = new ArrayList<>();
            for (int date : dates) {
                TLRPC.Message same = null;
                int sameDate = 0;
                int only = 0;
                for (TLRPC.Message m : ((TLRPC.messages_Messages) response).messages) {
                    if (m.date == date) {
                        sameDate++;
                        only = m.id;
                        if (same == null && plain(m.message).equals(plain(text))) {
                            same = m;
                        }
                    }
                }
                if (same != null) {
                    ids.add(same.id);
                } else if (sameDate == 1) {
                    ids.add(only);
                }
            }
            if (ids.isEmpty()) {
                return;
            }
            AndroidUtilities.runOnUIThread(() -> mc.deleteMessages(ids, null, null, s.dialogId, 0, true, org.telegram.ui.ChatActivity.MODE_SCHEDULED));
        });
    }
}

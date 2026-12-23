/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chats the AI handed over to the owner. A flagged chat sorts to the top of the chat list (hook in
 * MessagesController.dialogComparator), shows a red "Needs you" mark (hook in DialogCell) and gets
 * a notification. The flag clears when the owner opens the chat.
 */
public final class NeedsYou {

    public enum Reason {
        UNKNOWN("Question the AI was not taught"),
        VOICE("Voice message"),
        MEDIA("Photo, file or sticker"),
        ABUSE("Abusive language or threat"),
        SPAM("Spam-like / repeated messages"),
        PROVIDERS_FAILED("All AI keys failed"),
        BOT_QUESTION("Asked if they are talking to a bot"),
        PAYMENT_MISSING("Asked for payment details (source not set)"),
        SHARE_FAILED("Could not share a saved post"),
        CONSENT_WAIT("Asked to allow AI replies — waiting for YES/NO"),
        NO_CONSENT("Said no to AI replies — answer personally");

        public final String label;

        Reason(String label) {
            this.label = label;
        }
    }

    public static final class Flag {
        public final int account;
        public final long userId;
        public final Reason reason;
        public final String detail;
        public final long time;

        Flag(int account, long userId, Reason reason, String detail, long time) {
            this.account = account;
            this.userId = userId;
            this.reason = reason;
            this.detail = detail == null ? "" : detail;
            this.time = time;
        }
    }

    private static final String PREFS = "conuse_ai_flags";
    private static final String CHANNEL = "conuse_needs_you";
    private static final ConcurrentHashMap<Integer, ConcurrentHashMap<Long, Flag>> flags = new ConcurrentHashMap<>();
    private static volatile boolean loaded;

    private NeedsYou() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (NeedsYou.class) {
            if (loaded) {
                return;
            }
            for (Map.Entry<String, ?> e : prefs().getAll().entrySet()) {
                try {
                    String[] parts = e.getKey().split(":");
                    JSONObject o = new JSONObject(String.valueOf(e.getValue()));
                    int account = Integer.parseInt(parts[0]);
                    long uid = Long.parseLong(parts[1]);
                    Reason reason = Reason.valueOf(o.optString("r", "UNKNOWN"));
                    map(account).put(uid, new Flag(account, uid, reason, o.optString("d"), o.optLong("t")));
                } catch (Exception ignore) {
                }
            }
            loaded = true;
        }
    }

    /** Read the saved flags again (an ID moved to another slot). */
    public static void reload() {
        synchronized (NeedsYou.class) {
            flags.clear();
            loaded = false;
        }
        ensureLoaded();
    }

    private static ConcurrentHashMap<Long, Flag> map(int account) {
        ConcurrentHashMap<Long, Flag> m = flags.get(account);
        if (m == null) {
            m = new ConcurrentHashMap<>();
            ConcurrentHashMap<Long, Flag> prev = flags.putIfAbsent(account, m);
            if (prev != null) {
                m = prev;
            }
        }
        return m;
    }

    public static Flag get(int account, long userId) {
        ensureLoaded();
        ConcurrentHashMap<Long, Flag> m = flags.get(account);
        return m == null ? null : m.get(userId);
    }

    public static boolean isFlagged(int account, long userId) {
        return get(account, userId) != null;
    }

    public static List<Flag> all() {
        ensureLoaded();
        List<Flag> out = new ArrayList<>();
        for (ConcurrentHashMap<Long, Flag> m : flags.values()) {
            for (Flag f : m.values()) {
                if (f.account < com.conuse.accounts.SlotOwners.ASIDE) {
                    out.add(f);
                }
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    /** Must run on the UI thread. */
    public static void flag(int account, long userId, Reason reason, String detail) {
        ensureLoaded();
        long now = System.currentTimeMillis();
        map(account).put(userId, new Flag(account, userId, reason, detail, now));
        try {
            prefs().edit().putString(account + ":" + userId,
                    new JSONObject().put("r", reason.name()).put("d", detail == null ? "" : detail).put("t", now).toString()).apply();
        } catch (Exception ignore) {
        }
        refreshDialogs(account);
        notifyOwner(account, userId, reason);
    }

    /** Must run on the UI thread. */
    public static void clear(int account, long userId) {
        ensureLoaded();
        ConcurrentHashMap<Long, Flag> m = flags.get(account);
        if (m == null || m.remove(userId) == null) {
            return;
        }
        prefs().edit().remove(account + ":" + userId).apply();
        try {
            NotificationManagerCompat.from(ApplicationLoader.applicationContext).cancel(notificationId(account, userId));
        } catch (Exception ignore) {
        }
        refreshDialogs(account);
    }

    public static void clearAll() {
        ensureLoaded();
        for (Flag f : all()) {
            clear(f.account, f.userId);
        }
    }

    /** Sort hook: flagged chats first (newest flag first). 0 when neither or both are equal. */
    public static int compare(int account, long dialog1, long dialog2) {
        if (!loaded) {
            ensureLoaded();
        }
        ConcurrentHashMap<Long, Flag> m = flags.get(account);
        if (m == null || m.isEmpty()) {
            return 0;
        }
        Flag f1 = dialog1 > 0 ? m.get(dialog1) : null;
        Flag f2 = dialog2 > 0 ? m.get(dialog2) : null;
        if (f1 == null && f2 == null) {
            return 0;
        }
        if (f1 == null) {
            return 1;
        }
        if (f2 == null) {
            return -1;
        }
        return Long.compare(f2.time, f1.time);
    }

    static void refreshDialogs(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            MessagesController mc = MessagesController.getInstance(account);
            mc.sortDialogs(null);
            NotificationCenter nc = NotificationCenter.getInstance(account);
            nc.postNotificationName(NotificationCenter.dialogsNeedReload);
            nc.postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
        });
    }

    private static int notificationId(int account, long userId) {
        return 0x6E590000 ^ (int) (userId * 31 + account);
    }

    private static void notifyOwner(int account, long userId, Reason reason) {
        try {
            Context ctx = ApplicationLoader.applicationContext;
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, ctx.getString(R.string.conuse_ai_needs_you_channel), NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
            TLRPC.User user = MessagesController.getInstance(account).getUser(userId);
            String name = user == null ? String.valueOf(userId) : UserObject.getUserName(user);

            Intent intent = new Intent(ctx, LaunchActivity.class);
            intent.setAction("com.tmessages.openchat" + Math.random() + Integer.MAX_VALUE);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            intent.putExtra("userId", userId);
            intent.putExtra("currentAccount", account);
            PendingIntent pi = PendingIntent.getActivity(ctx, notificationId(account, userId), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.notification)
                    .setContentTitle(ctx.getString(R.string.conuse_ai_needs_you_title, name))
                    .setContentText(reason.label)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            NotificationManagerCompat.from(ctx).notify(notificationId(account, userId), b.build());
        } catch (Exception ignore) {
            // no notification permission: the chat is still marked and moved to the top
        }
    }
}

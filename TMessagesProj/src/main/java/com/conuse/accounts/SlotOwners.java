package com.conuse.accounts;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.accounts.core.SlotKeys;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Who lives in which slot. CRM people, AI settings and schedules are stored by slot number; after "log out,
 * then log in with another ID" the new ID got the old one's customers. Now the old ID's data is put aside
 * (a number no slot has) and comes back when that ID logs in again, in whatever slot. UI thread.
 */
public final class SlotOwners {

    /** Numbers from here on are "put aside", never a real slot. */
    public static final int ASIDE = 1_000_000;

    private static final long[] seen = new long[UserConfig.MAX_ACCOUNT_COUNT];

    private SlotOwners() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("conuse_accounts", Context.MODE_PRIVATE);
    }

    /** At app start: remember who is where. */
    public static void start() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if ((a == 0 || AccountSlots.isUsed(a)) && UserConfig.getInstance(a).isClientActivated()) {
                onUser(a, UserConfig.getInstance(a).getClientUserId());
            }
        }
    }

    /** Called whenever a slot's user is saved; cheap when nothing changed. */
    public static void onUser(int slot, long userId) {
        if (slot < 0 || slot >= seen.length || userId == 0 || seen[slot] == userId) {
            return;
        }
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> onUser(slot, userId));
            return;
        }
        seen[slot] = userId;
        try {
            settle(slot, userId);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void settle(int slot, long userId) {
        SharedPreferences p = prefs();
        long before = p.getLong("owner_" + slot, 0);
        if (before == userId) {
            return;
        }
        SharedPreferences.Editor e = p.edit();
        if (before != 0) {
            int aside = p.getInt("aside_next", ASIDE);
            move(slot, aside);
            e.putInt("aside_next", aside + 1).putInt("aside_" + before, aside);
        }
        int home = p.getInt("aside_" + userId, -1);
        if (home < 0) {
            for (Map.Entry<String, ?> o : p.getAll().entrySet()) {
                if (o.getKey().startsWith("owner_") && o.getValue() instanceof Long && (Long) o.getValue() == userId) {
                    int s = Integer.parseInt(o.getKey().substring(6));
                    if (s != slot && !(AccountSlots.isUsed(s) && UserConfig.getInstance(s).getClientUserId() == userId)) {
                        home = s;
                    }
                }
            }
            if (home >= 0) {
                e.remove("owner_" + home);
                seen[home] = 0;
            }
        }
        if (home >= 0) {
            move(home, slot);
        }
        e.remove("aside_" + userId).putLong("owner_" + slot, userId).apply();
    }

    private static void move(int from, int to) {
        for (String name : new String[]{"conuse_ai", "conuse_ai_memory", "conuse_ai_newusers", "conuse_ai_flags"}) {
            SharedPreferences p = ApplicationLoader.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE);
            SharedPreferences.Editor e = p.edit();
            for (Map.Entry<String, Object> c : SlotKeys.move(p.getAll(), from, to).entrySet()) {
                put(e, c.getKey(), c.getValue());
            }
            e.apply();
        }
        com.conuse.ai.NewUsers.onSlotMoved(from, to);
        com.conuse.ai.NeedsYou.reload();
        com.conuse.schedule.Schedules.onSlotMoved(from, to);
        com.conuse.crm.Crm.onSlotMoved(from, to);
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor e, String key, Object v) {
        if (v == null) {
            e.remove(key);
        } else if (v instanceof Set) {
            e.putStringSet(key, new HashSet<>((Set<String>) v));
        } else if (v instanceof Long) {
            e.putLong(key, (Long) v);
        } else if (v instanceof Integer) {
            e.putInt(key, (Integer) v);
        } else if (v instanceof Boolean) {
            e.putBoolean(key, (Boolean) v);
        } else if (v instanceof Float) {
            e.putFloat(key, (Float) v);
        } else {
            e.putString(key, String.valueOf(v));
        }
    }
}

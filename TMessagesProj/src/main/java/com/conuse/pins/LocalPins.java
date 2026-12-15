package com.conuse.pins;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

/**
 * Unlimited pins (2026-12-12). Telegram's server allows only a few pinned chats. Conuse pins the
 * first ones on Telegram as usual (synced); every pin past that limit is kept on this phone:
 * sorted right under Telegram's pinned chats (newest on top), drawn with the pin icon, and
 * unpinned with the normal Unpin. Any chat type: channels, groups, users, bots.
 * Prefs {@code conuse_pins}: key "u" + Telegram user id → dialog ids in pin order (in backups).
 * Hooks (search "Conuse: unlimited pins"): DialogsActivity (isDialogPinned, limit check, pinDialog,
 * drag), MessagesController.dialogComparator, DialogCell pin icon.
 */
public final class LocalPins {

    private static final String PREFS = "conuse_pins";
    /** Telegram user id → pinned dialog ids, oldest first. */
    private static final HashMap<Long, ArrayList<Long>> lists = new HashMap<>();
    private static final HashMap<Long, HashSet<Long>> sets = new HashMap<>();

    private LocalPins() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static long userId(int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            return 0;
        }
        return UserConfig.getInstance(account).getClientUserId();
    }

    private static synchronized ArrayList<Long> list(long uid) {
        ArrayList<Long> l = lists.get(uid);
        if (l == null) {
            l = new ArrayList<>();
            String raw = prefs().getString("u" + uid, "");
            for (String part : raw.split(",")) {
                part = part.trim();
                if (part.isEmpty()) {
                    continue;
                }
                try {
                    long id = Long.parseLong(part);
                    if (!l.contains(id)) {
                        l.add(id);
                    }
                } catch (NumberFormatException ignore) {
                }
            }
            lists.put(uid, l);
            sets.put(uid, new HashSet<>(l));
        }
        return l;
    }

    private static synchronized void save(long uid) {
        ArrayList<Long> l = list(uid);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(l.get(i));
        }
        sets.put(uid, new HashSet<>(l));
        prefs().edit().putString("u" + uid, sb.toString()).apply();
    }

    /** Cheap: called while sorting and drawing the chat list. */
    public static boolean has(int account, long dialogId) {
        long uid = userId(account);
        if (uid == 0) {
            return false;
        }
        synchronized (LocalPins.class) {
            list(uid);
            HashSet<Long> s = sets.get(uid);
            return s != null && s.contains(dialogId);
        }
    }

    private static synchronized int index(long uid, long dialogId) {
        return list(uid).indexOf(dialogId);
    }

    /**
     * Sort hook. 0 = Telegram decides (either chat is pinned on Telegram, or neither is pinned here).
     * Phone pins come right after Telegram's pins, the newest phone pin first.
     */
    public static int compare(int account, TLRPC.Dialog d1, TLRPC.Dialog d2) {
        if (d1.pinned || d2.pinned) {
            return 0;
        }
        long uid = userId(account);
        if (uid == 0) {
            return 0;
        }
        boolean p1;
        boolean p2;
        synchronized (LocalPins.class) {
            list(uid);
            HashSet<Long> s = sets.get(uid);
            if (s == null || s.isEmpty()) {
                return 0;
            }
            p1 = s.contains(d1.id);
            p2 = s.contains(d2.id);
        }
        if (!p1 && !p2) {
            return 0;
        }
        if (p1 != p2) {
            return p1 ? -1 : 1;
        }
        return Integer.compare(index(uid, d2.id), index(uid, d1.id));
    }

    /** Telegram's limit for this list (main or archive), as DialogsActivity uses it. */
    private static int telegramLimit(int account, int folderId) {
        if (org.telegram.messenger.BuildVars.DEBUG_VERSION && prefs().getBoolean("test_all_local", false)) {
            return 0; // debug builds only: every pin stays on the phone (tests never change Telegram's pins)
        }
        MessagesController mc = MessagesController.getInstance(account);
        boolean premium = UserConfig.getInstance(account).isPremium();
        if (folderId != 0) {
            return premium ? mc.maxFolderPinnedDialogsCountPremium : mc.maxFolderPinnedDialogsCountDefault;
        }
        return premium ? mc.config.maxPinnedDialogsCountPremium.get() : mc.config.maxPinnedDialogsCountDefault.get();
    }

    private static int telegramPinned(int account, int folderId, boolean secret) {
        int n = 0;
        ArrayList<TLRPC.Dialog> dialogs = MessagesController.getInstance(account).getDialogs(folderId);
        for (int i = 0, N = dialogs.size(); i < N; i++) {
            TLRPC.Dialog d = dialogs.get(i);
            if (d instanceof TLRPC.TL_dialogFolder || !d.pinned) {
                continue;
            }
            if (DialogObject.isEncryptedDialog(d.id) == secret) {
                n++;
            }
        }
        return n;
    }

    /**
     * Hook in DialogsActivity.pinDialog (lists without a folder tab). Returns null when Telegram
     * should pin/unpin as usual, true when Conuse did it on this phone.
     */
    public static Boolean onPin(int account, int folderId, long dialogId, boolean pin) {
        long uid = userId(account);
        if (uid == 0) {
            return null;
        }
        if (!pin) {
            boolean removed;
            synchronized (LocalPins.class) {
                removed = list(uid).remove(Long.valueOf(dialogId));
                if (removed) {
                    save(uid);
                }
            }
            if (!removed) {
                return null; // pinned on Telegram
            }
            refresh(account);
            return true;
        }
        if (has(account, dialogId)) {
            return true;
        }
        if (telegramPinned(account, folderId, DialogObject.isEncryptedDialog(dialogId)) < telegramLimit(account, folderId)) {
            return null; // Telegram still has room: a normal, synced pin
        }
        synchronized (LocalPins.class) {
            list(uid).add(dialogId);
            save(uid);
        }
        refresh(account);
        return true;
    }

    private static void refresh(int account) {
        MessagesController.getInstance(account).sortDialogs(null);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
    }

    /** After a backup restore. */
    public static synchronized void reload() {
        lists.clear();
        sets.clear();
    }
}

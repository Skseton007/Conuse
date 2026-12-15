/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.accounts;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;

import java.io.File;

/**
 * Account slots beyond upstream's.
 *
 * Conuse raises UserConfig.MAX_ACCOUNT_COUNT to 1000 and drops the free-tier cap. Upstream touched
 * every slot at launch (config, database, connection); with 1000 slots that would be 1000 threads.
 * So the first {@link #UPSTREAM_SLOTS} slots behave exactly as upstream and the rest exist only
 * while they hold an account ("used", kept in a small registry) or are being logged into (their
 * ConnectionsManager was created on demand). Loops over all slots skip the others via
 * {@link #isLive(int)}.
 */
public final class AccountSlots {

    /** Slots that upstream always started. */
    public static final int UPSTREAM_SLOTS = 4;
    /** Cap before Conuse 1000 slots (used once to build the registry). */
    private static final int OLD_CAP = 32;

    private static final Object lock = new Object();
    private static volatile boolean[] used;

    private AccountSlots() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("conuse_accounts", Context.MODE_PRIVATE);
    }

    private static boolean[] used() {
        boolean[] u = used;
        if (u != null) {
            return u;
        }
        synchronized (lock) {
            if (used != null) {
                return used;
            }
            u = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
            String saved = prefs().getString("used", null);
            if (saved == null) {
                // first run of this version: look at the slots older versions could use
                File dir = new File(ApplicationLoader.applicationContext.getApplicationInfo().dataDir, "shared_prefs");
                for (int a = 0; a < OLD_CAP; a++) {
                    String name = a == 0 ? "userconfing" : "userconfig" + a;
                    if (new File(dir, name + ".xml").exists()
                            && ApplicationLoader.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE).getString("user", null) != null) {
                        u[a] = true;
                    }
                }
                used = u;
                save();
            } else {
                for (String part : saved.split(",")) {
                    try {
                        int a = Integer.parseInt(part.trim());
                        if (a >= 0 && a < u.length) {
                            u[a] = true;
                        }
                    } catch (NumberFormatException ignore) {
                    }
                }
                used = u;
            }
            return u;
        }
    }

    private static void save() {
        StringBuilder b = new StringBuilder();
        boolean[] u = used;
        for (int a = 0; a < u.length; a++) {
            if (u[a]) {
                if (b.length() > 0) b.append(',');
                b.append(a);
            }
        }
        prefs().edit().putString("used", b.toString()).apply();
    }

    /** Called by UserConfig when a slot's saved user appears or goes away. */
    public static void setUsed(int account, boolean value) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            return;
        }
        boolean[] u = used();
        if (u[account] != value) {
            synchronized (lock) {
                u[account] = value;
                save();
            }
        }
    }

    /** Whether the slot holds a saved account (cheap: no config or controller is created). */
    public static boolean isUsed(int account) {
        return account >= 0 && account < UserConfig.MAX_ACCOUNT_COUNT && used()[account];
    }

    /** Whether launch-time code should start this slot's controllers and connection. */
    public static boolean shouldStartAtLaunch(int account) {
        return account < UPSTREAM_SLOTS || isUsed(account);
    }

    /**
     * Whether code that walks over all slots should touch this one: started at launch, or its
     * connection exists (a login in progress on a new slot).
     */
    public static boolean isLive(int account) {
        return shouldStartAtLaunch(account) || ConnectionsManager.conuseHasInstance(account);
    }

    /** For loops that clear per-slot preference files: only files that exist. */
    public static boolean prefsExist(String name) {
        return new File(new File(ApplicationLoader.applicationContext.getApplicationInfo().dataDir, "shared_prefs"), name + ".xml").exists();
    }

    /**
     * Whether a slot holds an account (logged in, or a saved user in its config). Reads the saved
     * config directly so it is right even before UserConfig.loadConfig() ran.
     */
    public static boolean hasAccount(int account) {
        if (account == 0) {
            return true; // slot 0 always behaves as upstream
        }
        if (UserConfig.getInstance(account).isClientActivated() || isUsed(account)) {
            return true;
        }
        return prefsExist("userconfig" + account) && ApplicationLoader.applicationContext
                .getSharedPreferences("userconfig" + account, Context.MODE_PRIVATE)
                .getString("user", null) != null;
    }
    /**
     * One-time cleanup after updating from a version that touched every slot (update Phase 7):
     * deletes the empty database of every slot without an account, and for slots that are not
     * started at launch also their small connection files and the folder. Slots with an account
     * (saved user) are never touched. Runs in the background once.
     */
    public static void cleanupEmptySlotsOnce() {
        if (prefs().getBoolean("cleaned_v1", false)) {
            return;
        }
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            File files = ApplicationLoader.getFilesDirFixed();
            for (int a = 1; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (hasAccount(a) || ConnectionsManager.conuseHasInstance(a) && a >= UPSTREAM_SLOTS) {
                    continue;
                }
                File dir = new File(files, "account" + a);
                if (!dir.isDirectory()) {
                    continue;
                }
                removeLeftoverDatabase(a, dir);
                if (a >= UPSTREAM_SLOTS && !ConnectionsManager.conuseHasInstance(a)) {
                    for (String name : new String[]{"tgnet.dat", "tgnet_engine.dat", "dc2conf.dat", "stats2.dat"}) {
                        new File(dir, name).delete();
                    }
                    String[] left = dir.list();
                    if (left != null && left.length == 0) {
                        dir.delete();
                    }
                }
            }
            prefs().edit().putBoolean("cleaned_v1", true).apply();
        });
    }

    /**
     * Removes the leftover empty database of a slot without an account (older Conuse versions
     * created one for every slot, ~2.8 MB each). Only called for slots where hasAccount() is false,
     * so a logged-in account's data is never touched. The folder is removed only when empty.
     */
    public static void removeLeftoverDatabase(int account, File dir) {
        if (hasAccount(account) || dir == null || !dir.isDirectory()) {
            return;
        }
        for (String name : new String[]{"cache4.db", "cache4.db-wal", "cache4.db-shm", "cache4.db-journal"}) {
            new File(dir, name).delete();
        }
        String[] left = dir.list();
        if (left != null && left.length == 0) {
            dir.delete();
        }
    }
}

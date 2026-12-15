/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.accounts;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The user's own account order and default account.
 *
 * Stored by Telegram user id (not slot number), in prefs {@code conuse_account_order}, so it
 * survives backup/restore on another phone where the same accounts sit in other slots. Accounts not
 * in the saved order (new logins) come after the ordered ones, oldest login first, so a new account
 * lands at the bottom. Every account list in the app sorts with {@link #compare(int, int)}.
 */
public final class AccountOrder {

    public static final String PREFS = "conuse_account_order";

    private AccountOrder() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static List<Long> savedOrder() {
        ArrayList<Long> list = new ArrayList<>();
        String s = prefs().getString("order", "");
        if (s == null || s.isEmpty()) {
            return list;
        }
        for (String part : s.split(",")) {
            try {
                list.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignore) {
            }
        }
        return list;
    }

    private static long userId(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }

    /** Comparator for slot numbers of logged-in accounts. */
    public static int compare(int a, int b) {
        List<Long> order = savedOrder();
        int pa = order.indexOf(userId(a));
        int pb = order.indexOf(userId(b));
        if (pa >= 0 && pb >= 0) {
            return Integer.compare(pa, pb);
        }
        if (pa >= 0) {
            return -1;
        }
        if (pb >= 0) {
            return 1;
        }
        return Long.compare(UserConfig.getInstance(a).loginTime, UserConfig.getInstance(b).loginTime);
    }

    /** Logged-in slots in the user's order. */
    public static ArrayList<Integer> sortedAccounts() {
        ArrayList<Integer> list = new ArrayList<>();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (AccountSlots.isLive(a) && UserConfig.getInstance(a).isClientActivated()) {
                list.add(a);
            }
        }
        sort(list);
        return list;
    }

    public static void sort(List<Integer> slots) {
        final List<Long> order = savedOrder();
        Collections.sort(slots, (a, b) -> {
            int pa = order.indexOf(userId(a));
            int pb = order.indexOf(userId(b));
            if (pa >= 0 && pb >= 0) return Integer.compare(pa, pb);
            if (pa >= 0) return -1;
            if (pb >= 0) return 1;
            return Long.compare(UserConfig.getInstance(a).loginTime, UserConfig.getInstance(b).loginTime);
        });
    }

    /** Saves the order of these slots (as user ids). */
    public static void setOrder(List<Integer> slots) {
        StringBuilder b = new StringBuilder();
        for (int a : slots) {
            long id = userId(a);
            if (id == 0) continue;
            if (b.length() > 0) b.append(',');
            b.append(id);
        }
        prefs().edit().putString("order", b.toString()).apply();
    }

    /** User id of the default account, 0 = none chosen. */
    public static long defaultUserId() {
        return prefs().getLong("default", 0);
    }

    public static boolean isDefault(int account) {
        long id = defaultUserId();
        return id != 0 && id == userId(account);
    }

    public static void setDefault(int account) {
        prefs().edit().putLong("default", account < 0 ? 0 : userId(account)).apply();
    }

    /** Slot of the default account; when it was removed, the first account in the user's order. -1 = no default chosen. */
    public static int defaultAccount() {
        long id = defaultUserId();
        if (id == 0) {
            return -1;
        }
        ArrayList<Integer> list = sortedAccounts();
        for (int a : list) {
            if (userId(a) == id) {
                return a;
            }
        }
        return list.isEmpty() ? -1 : list.get(0);
    }

    /** Cold start: open the default account (called once per process, after configs are loaded). */
    public static void applyOnColdStart() {
        try {
            int a = defaultAccount();
            if (a >= 0 && a != UserConfig.selectedAccount) {
                UserConfig.selectedAccount = a;
            }
        } catch (Throwable ignore) {
        }
    }
}

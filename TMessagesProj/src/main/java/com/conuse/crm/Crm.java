/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import com.conuse.accounts.AccountSlots;

import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The CRM module (spec {@code Downloads\Conuse CRM Prompt EN.md}). Personal one-to-one chats
 * only, data only on the phone ({@link CrmDb}), no service of its own: incoming/outgoing messages
 * arrive through the AI module's existing hooks ({@link CrmHooks}), sends happen at exact alarms
 * ({@link CrmSender}), the first scan and AI batches run only while the app is open.
 */
public final class Crm {

    /** One low-priority background thread for every database read/write. */
    public static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "conuse-crm");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private static volatile int[] trackedCache;

    /** The people, tags, sales and planned messages of an ID follow it to its new slot. */
    public static void onSlotMoved(int from, int to) {
        IO.execute(() -> {
            try {
                CrmDb.get().moveAccount(from, to);
            } catch (Exception e) {
                org.telegram.messenger.FileLog.e(e);
            }
            org.telegram.messenger.AndroidUtilities.runOnUIThread(Crm::invalidateAccounts);
        });
    }

    private Crm() {
    }

    public static boolean enabled() {
        return CrmPrefs.enabled();
    }

    /** Whether this account slot is one the owner ticked for the CRM. */
    public static boolean isTracked(int account) {
        if (!CrmPrefs.enabled()) {
            return false;
        }
        for (int a : trackedSlots()) {
            if (a == account) {
                return true;
            }
        }
        return false;
    }

    /** Slots of the ticked accounts that are logged in. */
    public static int[] trackedSlots() {
        int[] c = trackedCache;
        if (c != null) {
            return c;
        }
        Set<String> ids = CrmPrefs.accounts();
        List<Integer> out = new ArrayList<>();
        boolean allLoaded = true;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!AccountSlots.isUsed(a) && a != 0) {
                continue;
            }
            UserConfig uc = UserConfig.getInstance(a);
            if (!uc.isConfigLoaded()) {
                allLoaded = false; // asked before the app loaded this account (cold start): don't keep the answer
            }
            if (uc.isClientActivated() && ids.contains(String.valueOf(uc.getClientUserId()))) {
                out.add(a);
            }
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) {
            r[i] = out.get(i);
        }
        if (allLoaded) {
            trackedCache = r;
        }
        return r;
    }

    /** Slots shown in lists and numbers: the ticked accounts, plus fake test people in test builds. */
    public static int[] listSlots() {
        int[] t = trackedSlots();
        if (!org.telegram.messenger.BuildVars.DEBUG_VERSION) {
            return t;
        }
        int[] r = java.util.Arrays.copyOf(t, t.length + 1);
        r[t.length] = CrmTestData.FAKE_ACC;
        return r;
    }

    /** All logged-in slots (for the account picker). */
    public static List<Integer> loggedInSlots() {
        List<Integer> out = new ArrayList<>();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if ((a == 0 || AccountSlots.isUsed(a)) && UserConfig.getInstance(a).isClientActivated()) {
                out.add(a);
            }
        }
        return out;
    }

    public static void invalidateAccounts() {
        trackedCache = null;
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
            Welcome.start(); // a newly ticked account gets the welcome too
            com.conuse.push.KeepAlive.refresh(org.telegram.messenger.ApplicationLoader.applicationContext); // and stays connected
        });
    }

    /** First switch-on: the default (current) account is ticked. */
    public static void enable(boolean on) {
        if (on && CrmPrefs.accounts().isEmpty()) {
            java.util.HashSet<String> s = new java.util.HashSet<>();
            s.add(String.valueOf(UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId()));
            CrmPrefs.setAccounts(s);
        }
        CrmPrefs.setEnabled(on);
        invalidateAccounts();
        CrmSender.reschedule();
    }
}

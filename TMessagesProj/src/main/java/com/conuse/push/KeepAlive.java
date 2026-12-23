/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.push;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.conuse.accounts.AccountSlots;
import com.conuse.ai.AiService;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;

/**
 * "Smart keep-alive" (battery update 2026-12-10, user decision).
 *
 * Conuse has no Firebase project, so Telegram's servers cannot push new messages to it, and phones
 * like Vivo freeze an app in the background: messages then only arrived when Conuse was opened.
 *
 * When there is no working push token, Conuse keeps Telegram's own light "push connection" open for
 * every logged-in account (one small socket per account; tgnet pings it every ~3 minutes and sleeps
 * the main connection) and keeps the process alive with ONE low-priority foreground service (the same
 * service auto-reply uses). Nothing else runs: the browser engine is not started, quiet tabs stay
 * quiet. Switch: Settings → Conuse → Battery → "Get messages in the background" (default on).
 */
public final class KeepAlive {

    private static final String PREFS = "conuse_battery";
    private static final String KEY_ON = "keep_alive";

    private KeepAlive() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The user's switch (default on). */
    public static boolean isEnabled() {
        return prefs().getBoolean(KEY_ON, true);
    }

    /** True when Telegram's servers can reach the app by push (a push token was registered). */
    public static boolean pushWorks() {
        return !TextUtils.isEmpty(SharedConfig.pushString);
    }

    /** Keep the background connection: switch on and no working push. */
    public static boolean wanted() {
        return isEnabled() && !pushWorks();
    }

    /** Hook in ConnectionsManager.isPushConnectionEnabled: forces Telegram's push connection on. */
    public static boolean forcePushConnection(int account) {
        try {
            return wanted() && staysAwake(account);
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Owner's rule (2026-12-23): only the open ID and the CRM's IDs stay connected in the background; an ID
     * with a channel job or AI auto-reply too. The others sleep ~10 s after their last work: Telegram's network
     * code never sleeps while a download or upload of that ID runs or waits. Their messages come when opened.
     */
    public static boolean staysAwake(int account) {
        if (account == UserConfig.selectedAccount || com.conuse.crm.Crm.isTracked(account)) {
            return true;
        }
        if (com.conuse.ai.AiSettings.isMasterOn()) {
            return true;
        }
        com.conuse.channels.ChannelJob job = com.conuse.channels.JobRunner.get().current();
        return job != null && job.account == account;
    }

    /** An ID that must not keep a connection now, whatever Telegram's own switch says. */
    public static boolean rests(int account) {
        try {
            return wanted() && !staysAwake(account);
        } catch (Throwable e) {
            return false;
        }
    }

    public static void setEnabled(Context context, boolean on) {
        prefs().edit().putBoolean(KEY_ON, on).apply();
        refresh(context);
    }

    /** Applies the current state: push connection of every live account + the foreground service. */
    public static void refresh(Context context) {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!AccountSlots.isLive(a) || !UserConfig.getInstance(a).isClientActivated()) {
                continue;
            }
            ConnectionsManager cm = ConnectionsManager.getInstance(a);
            cm.setPushConnectionEnabled(cm.isPushConnectionEnabled());
        }
        AiService.refresh(context);
    }
}

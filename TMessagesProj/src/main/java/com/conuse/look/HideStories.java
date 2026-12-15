package com.conuse.look;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.accounts.AccountSlots;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;

/**
 * "Hide stories" (2026-12-12): no stories anywhere in the app. The stories row above the chats, the
 * rings around photos, the story camera button and story posting are hidden, and stories are not
 * downloaded. Nothing is deleted on Telegram; switching it off brings everything back.
 * Pref {@code hide_stories} in {@code conuse_look} (part of backups). Default OFF.
 * Hooks (search "Conuse: hide stories"): StoriesController.hasStories / hasOnlySelfStories /
 * hasUnreadStories / loadStories, MessagesController.storiesEnabled, DialogsActivity stories row.
 */
public final class HideStories {

    private static final String KEY = "hide_stories";
    private static volatile Boolean on;

    private HideStories() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("conuse_look", Context.MODE_PRIVATE);
    }

    /** Cheap: called while drawing chat rows. */
    public static boolean on() {
        Boolean v = on;
        if (v == null) {
            v = prefs().getBoolean(KEY, false);
            on = v;
        }
        return v;
    }

    /** UI thread. Redraws the chat lists of every logged-in account; loads stories again when shown. */
    public static void set(boolean hide) {
        on = hide;
        prefs().edit().putBoolean(KEY, hide).apply();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!AccountSlots.isLive(a) || !UserConfig.getInstance(a).isClientActivated()) {
                continue;
            }
            if (!hide) {
                MessagesController.getInstance(a).getStoriesController().loadStories();
            }
            NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.storiesUpdated);
            NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.storiesEnabledUpdate);
        }
    }
}

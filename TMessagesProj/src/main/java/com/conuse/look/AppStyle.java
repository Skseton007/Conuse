/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.look;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.Theme;

/**
 * App style: "CRM style" (default; the CRM's iOS-like look across the whole app) or "Classic"
 * (the look Conuse had before). CRM style = two built-in themes (light + night, files from
 * conuse-tools/make_crm_themes.py) + iOS switches ({@link #crm}) + rounded grouped cards in
 * Conuse's own screens. Switching back to Classic restores the themes in use before.
 * Prefs: {@code conuse_look} keys {@code style}, {@code prev_day}, {@code prev_accent}, {@code prev_night}.
 */
public final class AppStyle {

    public static final String DAY = "Conuse CRM";
    public static final String NIGHT = "Conuse CRM Night";
    public static final String CRM = "crm";
    public static final String CLASSIC = "classic";

    /** Read on every switch / card draw: kept in a field, not in prefs. */
    public static volatile boolean crm = true;
    private static boolean loaded;

    private AppStyle() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(Look.PREFS, Context.MODE_PRIVATE);
    }

    /** Cheap: true while CRM style is on. */
    public static boolean isCrm() {
        if (!loaded) {
            loaded = true;
            try {
                crm = !CLASSIC.equals(prefs().getString("style", CRM));
            } catch (Throwable ignore) {
            }
        }
        return crm;
    }

    public static String dayThemeName() {
        return isCrm() ? DAY : "Blue";
    }

    public static String nightThemeName() {
        return isCrm() ? NIGHT : "Dark Blue";
    }

    /** First start after the update: CRM style is the default, the old look is remembered for Classic. UI thread. */
    public static void applyDefaultOnce() {
        SharedPreferences p = prefs();
        if (p.contains("style")) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> set(CRM), 600);
    }

    /** UI thread. */
    public static void set(String style) {
        SharedPreferences p = prefs();
        boolean toCrm = CRM.equals(style);
        boolean dark = Theme.isCurrentThemeDark();
        if (toCrm) {
            Theme.ThemeInfo day = Theme.getTheme(DAY);
            Theme.ThemeInfo night = Theme.getTheme(NIGHT);
            if (day == null || night == null) {
                return;
            }
            SharedPreferences.Editor e = p.edit().putString("style", CRM);
            Theme.ThemeInfo curDay = Theme.getCurrentTheme();
            Theme.ThemeInfo curNight = Theme.getCurrentNightTheme();
            if (curDay != null && !DAY.equals(curDay.name) && !NIGHT.equals(curDay.name)) {
                e.putString("prev_day", curDay.getKey()).putInt("prev_accent", curDay.currentAccentId);
            }
            if (curNight != null && !NIGHT.equals(curNight.name) && !DAY.equals(curNight.name)) {
                e.putString("prev_night", curNight.getKey());
            }
            e.apply();
            crm = true;
            loaded = true;
            Theme.setCurrentNightTheme(night);
            Theme.saveAutoNightThemeConfig();
            Theme.ThemeInfo target = dark ? night : day;
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needSetDayNightTheme, target, false, null, -1);
        } else {
            p.edit().putString("style", CLASSIC).apply();
            crm = false;
            loaded = true;
            Theme.ThemeInfo day = Theme.getTheme(p.getString("prev_day", "Blue"));
            Theme.ThemeInfo night = Theme.getTheme(p.getString("prev_night", "Dark Blue"));
            if (day == null) {
                day = Theme.getTheme("Blue");
            }
            if (night == null) {
                night = Theme.getTheme("Dark Blue");
            }
            if (night != null) {
                Theme.setCurrentNightTheme(night);
                Theme.saveAutoNightThemeConfig();
            }
            Theme.ThemeInfo target = dark && night != null ? night : day;
            int accent = target == day ? p.getInt("prev_accent", -1) : -1;
            if (target != null) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needSetDayNightTheme, target, false, null, accent);
            }
        }
    }
}

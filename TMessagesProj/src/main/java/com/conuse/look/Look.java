/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.look;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.LauncherIconController;

import java.util.ArrayList;
import java.util.List;

/**
 * Theme quick controls on top of Telegram's own theme engine: light/dark, main colour (the base
 * theme's accent presets), app icon, and one-tap reset to the default look (Telegram's default
 * "Blue" colours, follow system dark mode, default icon). Choices are remembered in prefs
 * {@code conuse_look} for the backup.
 */
public final class Look {

    public static final String PREFS = "conuse_look";

    private Look() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isDark() {
        return Theme.isCurrentThemeDark();
    }

    /** Light or dark, and stop following the system/automatic night mode. */
    public static void setDark(boolean dark) {
        Theme.selectedAutoNightType = Theme.AUTO_NIGHT_TYPE_NONE;
        Theme.saveAutoNightThemeConfig();
        Theme.ThemeInfo t = Theme.getTheme(dark ? AppStyle.nightThemeName() : AppStyle.dayThemeName());
        if (t == null) {
            return;
        }
        prefs().edit().putBoolean("dark", dark).putBoolean("custom", true).apply();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needSetDayNightTheme, t, false, null, -1);
    }

    /** Accent presets of the theme in use (colour + id). */
    public static List<Theme.ThemeAccent> accents() {
        List<Theme.ThemeAccent> out = new ArrayList<>();
        Theme.ThemeInfo t = Theme.getActiveTheme();
        if (t != null && t.themeAccents != null) {
            for (Theme.ThemeAccent a : t.themeAccents) {
                if (a.id < 100 || a.accentColor != 0) {
                    out.add(a);
                }
                if (out.size() >= 12) {
                    break;
                }
            }
        }
        return out;
    }

    public static int currentAccentId() {
        Theme.ThemeInfo t = Theme.getActiveTheme();
        return t == null ? -1 : t.currentAccentId;
    }

    public static void setAccent(int accentId) {
        Theme.ThemeInfo t = Theme.getActiveTheme();
        if (t == null) {
            return;
        }
        prefs().edit().putInt("accent", accentId).putBoolean("custom", true).apply();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needSetDayNightTheme, t, t.isDark(), null, accentId);
    }

    /** Icons the user may pick (Premium-only icons only for Premium accounts — no Premium bypass). */
    public static List<LauncherIconController.LauncherIcon> icons(int account) {
        List<LauncherIconController.LauncherIcon> out = new ArrayList<>();
        boolean premium = UserConfig.getInstance(account).isPremium();
        for (LauncherIconController.LauncherIcon i : LauncherIconController.LauncherIcon.values()) {
            if (!i.premium || premium) {
                out.add(i);
            }
        }
        return out;
    }

    public static LauncherIconController.LauncherIcon currentIcon() {
        for (LauncherIconController.LauncherIcon i : LauncherIconController.LauncherIcon.values()) {
            if (LauncherIconController.isEnabled(i)) {
                return i;
            }
        }
        return LauncherIconController.LauncherIcon.DEFAULT;
    }

    public static void setIcon(LauncherIconController.LauncherIcon icon) {
        LauncherIconController.setIcon(icon);
        prefs().edit().putString("icon", icon.name()).putBoolean("custom", true).apply();
    }

    /** Applies any saved look choices (e.g. right after restoring a backup). UI thread. */
    public static void applySaved() {
        SharedPreferences p = prefs();
        if (!p.getBoolean("custom", false)) {
            return;
        }
        Theme.ThemeInfo target = Theme.getActiveTheme();
        boolean hasDark = p.contains("dark");
        if (hasDark) {
            boolean dark = p.getBoolean("dark", false);
            Theme.selectedAutoNightType = Theme.AUTO_NIGHT_TYPE_NONE;
            Theme.saveAutoNightThemeConfig();
            Theme.ThemeInfo t = Theme.getTheme(dark ? AppStyle.nightThemeName() : AppStyle.dayThemeName());
            if (t != null) {
                target = t;
            }
        }
        int accent = p.contains("accent") ? p.getInt("accent", -1) : -1;
        if (target != null && (hasDark || accent >= 0)) {
            NotificationCenter.getGlobalInstance().postNotificationName(
                    NotificationCenter.needSetDayNightTheme, target, target.isDark(), null, accent);
        }
        String iconName = p.getString("icon", null);
        if (iconName != null) {
            try {
                LauncherIconController.LauncherIcon icon = LauncherIconController.LauncherIcon.valueOf(iconName);
                if (!icon.premium || UserConfig.getInstance(UserConfig.selectedAccount).isPremium()) {
                    LauncherIconController.setIcon(icon);
                }
            } catch (Exception ignore) {
            }
        }
    }

    /** Telegram's default colours, follow the system's dark mode, default icon. */
    public static void reset() {
        if (currentIcon() != LauncherIconController.LauncherIcon.DEFAULT) {
            LauncherIconController.setIcon(LauncherIconController.LauncherIcon.DEFAULT);
        }
        Theme.ThemeInfo day = Theme.getTheme(AppStyle.dayThemeName());
        Theme.selectedAutoNightType = android.os.Build.VERSION.SDK_INT >= 29 ? Theme.AUTO_NIGHT_TYPE_SYSTEM : Theme.AUTO_NIGHT_TYPE_NONE;
        Theme.saveAutoNightThemeConfig();
        SharedPreferences keep = prefs();
        String style = keep.getString("style", null), pd = keep.getString("prev_day", null), pn = keep.getString("prev_night", null);
        int pa = keep.getInt("prev_accent", -1);
        SharedPreferences.Editor ed = keep.edit().clear();
        if (style != null) {
            ed.putString("style", style); // the app style (CRM / Classic) survives a look reset
        }
        if (pd != null) {
            ed.putString("prev_day", pd).putInt("prev_accent", pa);
        }
        if (pn != null) {
            ed.putString("prev_night", pn);
        }
        ed.apply();
        if (day != null) {
            int accent = day.firstAccentIsDefault ? Theme.DEFALT_THEME_ACCENT_ID : (day.themeAccents != null && !day.themeAccents.isEmpty() ? day.themeAccents.get(0).id : -1);
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needSetDayNightTheme, day, false, null, accent);
            Theme.checkAutoNightThemeConditions(true);
        }
    }
}

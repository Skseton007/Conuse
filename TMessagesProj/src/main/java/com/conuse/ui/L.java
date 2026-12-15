/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ui;

import org.telegram.messenger.LocaleController;

import java.util.Locale;

/**
 * English / Hindi text for Conuse screens. The release APK keeps no Android locale folders
 * (TMessagesProj_App: localeFilters "zz"), so values-hi would be dropped; the two texts live in code.
 * Hindi is used when the app language (Settings → Language) is Hindi.
 */
public final class L {

    private L() {
    }

    public static boolean hindi() {
        try {
            LocaleController.LocaleInfo info = LocaleController.getInstance().getCurrentLocaleInfo();
            if (info != null && info.shortName != null) {
                return info.shortName.toLowerCase(Locale.US).startsWith("hi");
            }
        } catch (Throwable ignore) {
        }
        return "hi".equals(Locale.getDefault().getLanguage());
    }

    public static String t(String english, String hindi) {
        return hindi() ? hindi : english;
    }
}

/*
 * Conuse - unofficial Telegram client. GPL v2 or later.
 */
package com.conuse.browser.ui;

import android.app.Activity;

/** The browser's "Clear browsing data" for the Storage page in the main settings. */
public final class BrowserStorage {

    private BrowserStorage() {
    }

    public static void clearData(Activity a) {
        if (a != null) {
            ClearDataDialog.show(a);
        }
    }
}

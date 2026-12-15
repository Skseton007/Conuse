/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.app.Activity;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.data.Passwords;
import com.conuse.browser.data.Profiles;
import com.conuse.browser.engine.BrowserEngine;

import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.CheckBoxCell;

/** Clear browsing data: choose cache, cookies + site data, history, site settings, passwords. */
final class ClearDataDialog {

    private ClearDataDialog() {
    }

    static void show(Activity a) {
        String[] labels = {"Cache (images and files)", "Cookies and site data", "History", "Site permissions and settings", "Saved passwords"};
        boolean[] on = {true, true, true, false, false};
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            CheckBoxCell cell = new CheckBoxCell(a, 1);
            cell.setText(labels[i], "", on[i], i < labels.length - 1);
            cell.setOnClickListener(v -> {
                on[idx] = !on[idx];
                cell.setChecked(on[idx], true);
            });
            box.addView(cell);
        }
        new AlertDialog.Builder(a)
                .setTitle("Clear browsing data")
                .setMessage("For the profile \"" + Profiles.currentName() + "\". Cookies and cache are cleared for all profiles.")
                .setView(box)
                .setPositiveButton("Clear", (d, w) -> {
                    String profile = Profiles.current();
                    long flags = 0;
                    if (on[0]) flags |= 6L; // ALL_CACHES
                    if (on[1]) flags |= 1L | 16L | 32L; // COOKIES | DOM_STORAGES | AUTH_SESSIONS
                    if (on[3]) flags |= 192L; // SITE_SETTINGS (incl. PERMISSIONS)
                    if (on[2]) BrowserDb.get().clearHistory(profile);
                    if (on[3]) BrowserDb.get().clearSites(profile);
                    if (on[4]) Passwords.clear(profile);
                    if (flags != 0) {
                        if (BrowserEngine.EngineFactory.usesGecko()) {
                            com.conuse.browser.engine.gecko.GeckoHost.get().runtime().getStorageController().clearData(flags);
                        } else {
                            if (on[1]) {
                                android.webkit.CookieManager.getInstance().removeAllCookies(null);
                                android.webkit.WebStorage.getInstance().deleteAllData();
                            }
                            if (on[0]) {
                                try {
                                    new android.webkit.WebView(a).clearCache(true);
                                } catch (Throwable ignore) {
                                }
                            }
                        }
                    }
                    Toast.makeText(a, "Cleared", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.view.WindowManager;
import android.widget.LinearLayout;

import com.conuse.browser.core.UrlInput;
import com.conuse.browser.data.Passwords;
import com.conuse.browser.data.Profiles;

import org.telegram.ui.ActionBar.AlertDialog;

import java.util.List;

/** Saved logins of the current profile: show (after the phone's lock check), copy, delete. */
public class PasswordsActivity extends ScreenActivity {

    @Override
    protected String screenTitle() {
        return "Saved passwords";
    }

    @Override
    protected void build() {
        // no screenshots / recent-apps preview of passwords
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout list = section(null);
        List<Passwords.Login> logins = Passwords.list(Profiles.current(), null);
        if (logins.isEmpty()) {
            info(list, "No saved passwords. When you sign in on a site, Conuse offers to save the password. Passwords are encrypted with a key kept in Android's secure keystore and are never put in backups.");
            return;
        }
        for (Passwords.Login l : logins) {
            row(list, UrlInput.host(l.origin), l.username == null || l.username.isEmpty() ? "(no username)" : l.username, 0,
                    () -> showLogin(l), () -> confirmDelete(l));
        }
        info(null, "Long-press a login to delete it.");
    }

    private void showLogin(Passwords.Login l) {
        android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isDeviceSecure()) {
            android.content.Intent i = km.createConfirmDeviceCredentialIntent("Show password", "Confirm it's you to see the password");
            if (i != null) {
                pending = l;
                startActivityForResult(i, 81);
                return;
            }
        }
        reveal(l);
    }

    private Passwords.Login pending;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 81 && resultCode == RESULT_OK && pending != null) {
            reveal(pending);
        }
        pending = null;
    }

    private void reveal(Passwords.Login l) {
        new AlertDialog.Builder(this)
                .setTitle(UrlInput.host(l.origin))
                .setMessage("Username: " + (l.username == null ? "" : l.username) + "\nPassword: " + l.password)
                .setPositiveButton("Copy password", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        android.content.ClipData clip = android.content.ClipData.newPlainText("password", l.password);
                        if (android.os.Build.VERSION.SDK_INT >= 24) {
                            android.os.PersistableBundle extras = new android.os.PersistableBundle();
                            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                            clip.getDescription().setExtras(extras);
                        }
                        cm.setPrimaryClip(clip);
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void confirmDelete(Passwords.Login l) {
        new AlertDialog.Builder(this)
                .setTitle("Delete this login?")
                .setMessage(UrlInput.host(l.origin) + (l.username == null || l.username.isEmpty() ? "" : " · " + l.username))
                .setPositiveButton("Delete", (d, w) -> {
                    Passwords.delete(l.guid);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

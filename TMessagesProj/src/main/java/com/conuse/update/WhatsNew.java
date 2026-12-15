/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

import com.conuse.ui.L;
import com.conuse.ui.Ui;
import com.conuse.update.core.NotesText;
import com.conuse.update.core.Release;
import com.conuse.update.core.UpdatePlan;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

import java.io.InputStream;

/**
 * "What's New" once, on the first start after Conuse was updated. Text: this version's GitHub release
 * notes when known (cached by the updater), else the copy bundled in the APK
 * (assets/conuse/whatsnew.md, written by the release routine from CHANGELOG.md).
 */
public final class WhatsNew {

    private WhatsNew() {
    }

    public static String inAppPart(String notes) {
        return NotesText.inAppPart(notes);
    }

    public static String plain(String md) {
        return NotesText.plain(md);
    }

    /** The notes bundled in this APK, "" when missing. */
    public static String bundled() {
        try (InputStream in = ApplicationLoader.applicationContext.getAssets().open("conuse/whatsnew.md")) {
            return NotesText.inAppPart(Updates.readAll(in));
        } catch (Exception e) {
            return "";
        }
    }

    /** Called when Conuse comes to the front (LaunchActivity.onResume). */
    public static void maybeShow(LaunchActivity activity) {
        SharedPreferences p = Updates.prefs();
        int code = Updates.installedCode();
        int seen = p.getInt("seen_code", 0);
        if (code <= 0 || seen == code) {
            return;
        }
        if (!org.telegram.messenger.UserConfig.getInstance(org.telegram.messenger.UserConfig.selectedAccount).isClientActivated()) {
            return; // not logged in yet (intro / login screens): show it after login instead
        }
        p.edit().putInt("seen_code", code).apply();
        boolean updated;
        if (seen > 0) {
            updated = code > seen;
        } else {
            // first start of a build that has the updater: show it if this install replaced an older one
            try {
                Context c = ApplicationLoader.applicationContext;
                PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
                updated = pi.lastUpdateTime - pi.firstInstallTime > 60_000;
            } catch (Exception e) {
                updated = false;
            }
        }
        if (!updated) {
            return;
        }
        // a finished update leaves no APK behind (each is 100-700 MB)
        UpdateDownload.state = UpdateDownload.State.IDLE;
        java.io.File[] old = UpdateDownload.updatesDir().listFiles();
        if (old != null) {
            for (java.io.File f : old) {
                f.delete();
            }
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (!activity.isFinishing()) {
                activity.presentFragment(new Page(code));
            }
        }, 1200);
    }

    /** The "What's New" page. */
    public static class Page extends BaseFragment {
        private final int code;

        public Page(int code) {
            this.code = code;
        }

        @Override
        public android.view.View createView(Context context) {
            Ui.setupActionBar(this, actionBar, L.t("What's New", "नया क्या है"));
            android.view.View[] out = new android.view.View[1];
            android.widget.LinearLayout content = Ui.scroll(context, out);
            fragmentView = out[0];
            Release r = UpdatePlan.byCode(Updates.releases(), code);
            String notes = r != null ? NotesText.inAppPart(r.notes) : "";
            if (notes.isEmpty()) {
                notes = bundled();
            }
            android.widget.LinearLayout card = Ui.card(context, content);
            card.addView(Ui.header(context, L.t("Conuse was updated to ", "Conuse अपडेट हुआ: ") + (r != null ? r.label() : Updates.installedName())));
            card.addView(Ui.body(context, notes.isEmpty()
                    ? L.t("Thanks for updating! See Settings → Update for details.", "अपडेट करने के लिए धन्यवाद! पूरी जानकारी Settings → Update में है।")
                    : NotesText.plain(notes)));
            card.addView(Ui.buttonRow(context, Ui.button(context, L.t("Got it", "ठीक है"), true, this::finishFragment)));
            return fragmentView;
        }
    }
}

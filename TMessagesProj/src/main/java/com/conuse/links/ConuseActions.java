/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.links;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.MotionEvent;
import android.view.View;

import com.conuse.ui.L;

import org.telegram.messenger.FileLog;

/**
 * Share and Course Store buttons (chat-list top bar and Settings). Plain actions: no popup, no dialog.
 */
public final class ConuseActions {

    private ConuseActions() {
    }

    /** Android's share sheet with the short Conuse message + download link. */
    public static void share(Context context) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Conuse")
                    .putExtra(Intent.EXTRA_TEXT, ConuseLinks.SHARE_MESSAGE);
            Intent chooser = Intent.createChooser(send, L.t("Share Conuse", "Conuse शेयर करें"));
            if (!(context instanceof Activity)) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(chooser);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /**
     * Opens the Course Store link at once in Conuse's own browser (its engine is started on the
     * finger-down, see {@link #prewarmOnTouch}). If that cannot open, the phone's default browser.
     */
    public static void openCourseStore(Context context) {
        Uri uri = Uri.parse(ConuseLinks.COURSE_STORE_URL);
        if (com.conuse.browser.ui.BrowserHostActivity.openFromTelegram(context, uri)) {
            return;
        }
        try {
            Intent view = new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE);
            if (!(context instanceof Activity)) {
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(view);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Starts the browser engine on the finger-down, a few hundred ms before the tap ends. */
    public static void prewarmOnTouch(View view) {
        view.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                com.conuse.ui.AppTabs.warmBrowserEngine();
            }
            return false;
        });
    }
}

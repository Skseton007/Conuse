/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.ui.L;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * The small "Update" badge next to the Telegram | Browser buttons. Visible only while a newer
 * version exists and the user has not hidden it for that version.
 * Tap = download the right APK for this phone at once (the Update page shows the progress).
 * Long-press = "don't remind me about this version" (still on Settings → Update).
 */
public final class UpdateBadge {

    private static final List<WeakReference<TextView>> badges = new ArrayList<>();
    private static boolean listening;

    private UpdateBadge() {
    }

    public static View create(Activity a, int text, int accent) {
        TextView b = new TextView(a);
        b.setText("↑ " + L.t("Update", "अपडेट"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        b.setTypeface(AndroidUtilities.bold());
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(10), 0, dp(10), 0);
        int fill = 0xFF34C759; // green: "new", distinct from the blue switcher
        b.setTextColor(0xFFFFFFFF);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(13));
        shape.setColor(fill);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape, null));
        b.setContentDescription(L.t("A Conuse update is available. Tap to download.", "Conuse अपडेट उपलब्ध है। डाउनलोड के लिए टैप करें।"));
        b.setOnClickListener(v -> UpdateActivity.openFrom(a, true));
        b.setOnLongClickListener(v -> {
            Updates.dismissBadge();
            Toast.makeText(a, L.t("Hidden for this version. You can still update in Settings → Update.",
                    "इस वर्ज़न के लिए छिपा दिया। Settings → Update में अब भी अपडेट कर सकते हैं।"), Toast.LENGTH_LONG).show();
            return true;
        });
        b.setVisibility(Updates.badge() ? View.VISIBLE : View.GONE);
        synchronized (badges) {
            badges.add(new WeakReference<>(b));
            if (!listening) {
                listening = true;
                Updates.addListener(UpdateBadge::refreshAll);
            }
        }
        return b;
    }

    static void refreshAll() {
        boolean show = Updates.badge();
        synchronized (badges) {
            for (int i = badges.size() - 1; i >= 0; i--) {
                TextView b = badges.get(i).get();
                if (b == null) {
                    badges.remove(i);
                } else if ((b.getVisibility() == View.VISIBLE) != show) {
                    b.setVisibility(show ? View.VISIBLE : View.GONE);
                }
            }
        }
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.branding;

import android.content.Context;
import android.graphics.Canvas;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

/**
 * The "uses the Telegram API" notice on the intro and login screens (About has it too).
 * Telegram API Terms of Service 2.2: users must be aware that the app uses the Telegram API; this
 * must be featured prominently in the in-app intro. Read with context.getString on purpose: the
 * branding rewrite (Telegram → Conuse) runs only on Telegram's own strings.
 */
public final class ApiNotice {

    private ApiNotice() {
    }

    public static String text(Context context) {
        return context.getString(R.string.conuse_api_notice);
    }

    /** Small grey centred text; follows the theme (the intro screen can switch day/night). */
    public static TextView view(Context context) {
        TextView v = new TextView(context) {
            @Override
            protected void onDraw(Canvas canvas) {
                int c = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
                if (getCurrentTextColor() != c) {
                    setTextColor(c);
                }
                super.onDraw(canvas);
            }
        };
        v.setText(text(context));
        v.setGravity(Gravity.CENTER);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        v.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        v.setLineSpacing(0, 1.1f);
        return v;
    }
}

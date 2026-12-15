/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Apple-style pieces for the CRM, built on Telegram's theme colours so light/dark and the Conuse
 * accent still apply: grouped rounded cards, iOS switches, pill chips, stat tiles, a translucent
 * ("frosted") tab bar, and blur behind dialogs on Android 12+. Plain views, no libraries.
 */
public final class CrmStyle {

    public static final int GREEN = 0xFF34C759, ORANGE = 0xFFFF9500, RED = 0xFFFF3B30, PURPLE = 0xFFAF52DE, BLUE = 0xFF007AFF,
            TEAL = 0xFF30B0C7, INDIGO = 0xFF5856D6, PINK = 0xFFFF2D55, GRAY = 0xFF8E8E93;

    private CrmStyle() {
    }

    public static int bg() {
        return Theme.getColor(Theme.key_windowBackgroundGray);
    }

    public static int card() {
        return Theme.getColor(Theme.key_windowBackgroundWhite);
    }

    public static int text() {
        return Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
    }

    public static int text2() {
        return Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
    }

    public static int accent() {
        return Theme.getColor(Theme.key_featuredStickers_addButton);
    }

    public static int divider() {
        return Theme.getColor(Theme.key_divider);
    }

    public static boolean dark() {
        return ColorUtils.calculateLuminance(card()) < 0.4;
    }

    public static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    /** Ripple on top of a rounded background. */
    public static Drawable pressable(int color, float radiusDp) {
        GradientDrawable mask = round(0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(Theme.getColor(Theme.key_listSelector)), round(color, radiusDp), mask);
    }

    public static TextView label(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(AndroidUtilities.bold());
        }
        return t;
    }

    /** Large title, iOS style. */
    public static TextView bigTitle(Context c, String s) {
        TextView t = label(c, s, 30, text(), true);
        t.setPadding(dp(20), dp(8), dp(20), dp(4));
        return t;
    }

    /** Grey small header above a group. */
    public static TextView groupHeader(Context c, String s) {
        TextView t = label(c, s.toUpperCase(java.util.Locale.getDefault()), 12.5f, text2(), false);
        t.setLetterSpacing(0.04f);
        t.setPadding(dp(32), dp(18), dp(32), dp(6));
        return t;
    }

    public static TextView footnote(Context c, String s) {
        TextView t = label(c, s, 12.5f, text2(), false);
        t.setPadding(dp(32), dp(6), dp(32), dp(4));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    /** A rounded group card added to {@code parent} with 16dp side margins. */
    public static LinearLayout group(Context c, LinearLayout parent) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(round(card(), 14));
        g.setClipToOutline(true);
        parent.addView(g, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 0, 16, 0));
        return g;
    }

    /** Hairline between rows inside a group (inset like iOS). */
    public static View hairline(Context c, int insetDp) {
        View v = new View(c);
        v.setBackgroundColor(divider());
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f))));
        ((LinearLayout.LayoutParams) v.getLayoutParams()).leftMargin = dp(insetDp);
        return v;
    }

    /** Coloured rounded square with a white icon (Settings-app look). */
    public static View iconTile(Context c, int icon, int color) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(round(color, 8));
        ImageView iv = new ImageView(c);
        iv.setImageResource(icon);
        iv.setColorFilter(0xFFFFFFFF);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        f.addView(iv, LayoutHelper.createFrame(20, 20, Gravity.CENTER));
        return f;
    }

    /**
     * A row: optional icon tile, title, optional subtitle, value on the right, chevron when it opens
     * something. Min height 52dp (big tap target).
     */
    public static LinearLayout row(Context c, int icon, int iconColor, String title, String sub, String value, Runnable onClick) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(14), dp(8), dp(12), dp(8));
        if (icon != 0) {
            r.addView(iconTile(c, icon, iconColor), LayoutHelper.createLinear(30, 30, 0, 0, 12, 0));
        }
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = label(c, title, 16, text(), false);
        col.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView s = label(c, sub, 13, text2(), false);
            s.setMaxLines(2);
            s.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(s);
        }
        r.addView(col, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        if (value != null && !value.isEmpty()) {
            TextView v = label(c, value, 15, text2(), false);
            v.setMaxWidth(dp(150));
            v.setSingleLine(true);
            v.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(v, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 8, 0, 4, 0));
        }
        if (onClick != null) {
            TextView chev = label(c, "›", 22, ColorUtils.setAlphaComponent(text2(), 160), false);
            r.addView(chev, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 4, -2, 0, 0));
            r.setBackground(Theme.getSelectorDrawable(false));
            r.setOnClickListener(v -> onClick.run());
        }
        return r;
    }

    public interface Toggle {
        void set(boolean on);
    }

    /** Row with an iOS switch; tapping anywhere toggles. */
    public static LinearLayout switchRow(Context c, int icon, int iconColor, String title, String sub, boolean on, Toggle toggle) {
        LinearLayout r = row(c, icon, iconColor, title, sub, null, null);
        IosSwitch sw = new IosSwitch(c);
        sw.setChecked(on, false);
        r.addView(sw, LayoutHelper.createLinear(51, 31, 8, 0, 2, 0));
        r.setBackground(Theme.getSelectorDrawable(false));
        r.setOnClickListener(v -> {
            boolean n = !sw.isChecked();
            sw.setChecked(n, true);
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            toggle.set(n);
        });
        return r;
    }

    /** Pill chip; selected = filled accent. */
    public static TextView chip(Context c, String s, boolean selected, int color) {
        TextView t = label(c, s, 14, selected ? 0xFFFFFFFF : (color != 0 ? color : text()), selected);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(34));
        t.setPadding(dp(14), dp(6), dp(14), dp(6));
        int base = color != 0 ? color : accent();
        t.setBackground(pressable(selected ? base : ColorUtils.setAlphaComponent(base, dark() ? 50 : 28), 17));
        return t;
    }

    /** Small coloured badge (tag / status) for list rows. */
    public static TextView badge(Context c, String s, int color) {
        TextView t = label(c, s, 11.5f, color, true);
        t.setPadding(dp(7), dp(2), dp(7), dp(2));
        t.setBackground(round(ColorUtils.setAlphaComponent(color, dark() ? 60 : 36), 9));
        t.setSingleLine(true);
        return t;
    }

    /** Stat tile: big number + caption, rounded card. */
    public static LinearLayout tile(Context c, String number, String caption, int color, Runnable onClick) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        t.setBackground(onClick != null ? pressable(card(), 14) : round(card(), 14));
        TextView n = label(c, number, 26, color, true);
        n.setSingleLine(true);
        t.addView(n);
        TextView cap = label(c, caption, 13, text2(), false);
        cap.setMaxLines(2);
        t.addView(cap);
        if (onClick != null) {
            t.setOnClickListener(v -> onClick.run());
        }
        return t;
    }

    /** Two tiles side by side. */
    public static LinearLayout tileRow(Context c, LinearLayout parent, View a, View b) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.addView(a, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 0, 0, 5, 0));
        if (b != null) {
            r.addView(b, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 5, 0, 0, 0));
        } else {
            r.addView(new View(c), LayoutHelper.createLinear(0, 1, 1f, 5, 0, 0, 0));
        }
        parent.addView(r, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 0, 16, 10));
        return r;
    }

    /** Big filled button (iOS "filled" style), 50dp high. */
    public static TextView bigButton(Context c, String s, int color, Runnable onClick) {
        TextView b = label(c, s, 16.5f, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        b.setBackground(pressable(color == 0 ? accent() : color, 14));
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** Tinted (light) button. */
    public static TextView softButton(Context c, String s, int color, Runnable onClick) {
        int base = color == 0 ? accent() : color;
        TextView b = label(c, s, 15, base, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(44));
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setBackground(pressable(ColorUtils.setAlphaComponent(base, dark() ? 55 : 30), 12));
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** Blur what is behind a dialog (Android 12+); a dim fallback otherwise. */
    public static void frost(Dialog d) {
        if (d == null || d.getWindow() == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                d.getWindow().getAttributes().setBlurBehindRadius(dp(18));
                d.getWindow().setAttributes(d.getWindow().getAttributes());
            } catch (Throwable ignore) {
            }
        }
    }

    /** Translucent bar colour (the "frosted" tab bar / header). */
    public static int glass() {
        return ColorUtils.setAlphaComponent(card(), 250);
    }

    /** iOS-style switch, 51x31dp, animated thumb. */
    public static final class IosSwitch extends View {
        private boolean checked;
        private float progress;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private ValueAnimator anim;

        public IosSwitch(Context c) {
            super(c);
            setLayerType(LAYER_TYPE_SOFTWARE, null); // thumb shadow
        }

        public boolean isChecked() {
            return checked;
        }

        public void setChecked(boolean on, boolean animate) {
            checked = on;
            if (anim != null) {
                anim.cancel();
            }
            if (!animate) {
                progress = on ? 1 : 0;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(progress, on ? 1 : 0);
            anim.setDuration(220);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            int off = dark() ? 0xFF39393D : 0xFFE9E9EA;
            paint.setColor(ColorUtils.blendARGB(off, GREEN, progress));
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, h / 2, h / 2, paint);
            float pad = dp(2);
            float r = h / 2 - pad;
            float cx = pad + r + (w - 2 * pad - 2 * r) * progress;
            paint.setColor(Color.WHITE);
            paint.setShadowLayer(dp(2), 0, dp(1), 0x33000000);
            canvas.drawCircle(cx, h / 2, r, paint);
            paint.clearShadowLayer();
        }
    }
}

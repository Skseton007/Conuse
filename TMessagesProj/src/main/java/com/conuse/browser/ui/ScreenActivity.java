/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Base for the browser's own screens (history, bookmarks, settings, extensions, ...): a plain
 * Activity with a Telegram-coloured top bar and a scrolling list, so they open on top of the
 * browser's task without going through Telegram's fragment stack.
 */
public abstract class ScreenActivity extends Activity {

    protected LinearLayout content;
    protected LinearLayout actions;
    private TextView titleView;

    protected abstract String screenTitle();

    /** Fills {@link #content}; called on create and by {@link #refresh()}. */
    protected abstract void build();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AndroidUtilities.runOnUIThread(ApplicationLoader::postInitApplication, 3000); // see BrowserHostActivity
        AndroidUtilities.checkDisplaySize(this, getResources().getConfiguration());
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // Conuse fix (2026-12-10): the app opts into Android's new back handling
            // (enableOnBackInvokedCallback=true), so Android 13+ never calls onBackPressed() here and Back left
            // the browser at once (video kept playing behind, page history ignored). Route Back to it again.
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
        }
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            v.setBackgroundColor(Theme.getColor(Theme.key_actionBarDefault));
            return insets;
        });

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Theme.getColor(Theme.key_actionBarDefault));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_ab_back);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_actionBarDefaultIcon), PorterDuff.Mode.SRC_IN));
        back.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_actionBarDefaultSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        back.setOnClickListener(v -> finish());
        top.addView(back, LayoutHelper.createLinear(54, 56));
        titleView = new TextView(this);
        titleView.setText(screenTitle());
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(Theme.getColor(Theme.key_actionBarDefaultTitle));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(titleView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 8, 0, 8, 0));
        actions = new LinearLayout(this);
        top.addView(actions, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 56));
        root.addView(top, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56));

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(24));
        scroll.addView(content);
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
        setContentView(root);
        getWindow().setStatusBarColor(Theme.getColor(Theme.key_actionBarDefault));
        getWindow().setNavigationBarColor(Theme.getColor(Theme.key_windowBackgroundGray));
        AndroidUtilities.setLightStatusBar(getWindow(), AndroidUtilities.computePerceivedBrightness(Theme.getColor(Theme.key_actionBarDefault)) > 0.721f);
        build();
    }

    protected void setScreenTitle(String t) {
        titleView.setText(t);
    }

    protected void refresh() {
        content.removeAllViews();
        build();
    }

    protected ImageView addAction(int icon, Runnable click) {
        ImageView v = new ImageView(this);
        v.setImageResource(icon);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_actionBarDefaultIcon), PorterDuff.Mode.SRC_IN));
        v.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_actionBarDefaultSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        v.setOnClickListener(x -> click.run());
        actions.addView(v, LayoutHelper.createLinear(48, 56));
        return v;
    }

    // ---- list helpers (Telegram look) ----

    protected LinearLayout section(String header) {
        if (header != null) {
            TextView h = new TextView(this);
            h.setText(header);
            h.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            h.setTypeface(AndroidUtilities.bold());
            h.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
            h.setPadding(dp(21), dp(15), dp(21), dp(6));
            h.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            content.addView(h, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        content.addView(box, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, header == null ? 12 : 0, 0, 0));
        return box;
    }

    protected TextView info(LinearLayout parent, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        t.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText4));
        t.setPadding(dp(21), dp(8), dp(21), dp(10));
        (parent == null ? content : parent).addView(t);
        return t;
    }

    /** A two-line row: title, subtitle, optional icon; tap and long-press actions. */
    protected View row(LinearLayout parent, String title, String sub, int icon, Runnable click, Runnable longClick) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setBackground(Theme.getSelectorDrawable(false));
        if (icon != 0) {
            ImageView iv = new ImageView(this);
            iv.setImageResource(icon);
            iv.setScaleType(ImageView.ScaleType.CENTER);
            iv.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
            row.addView(iv, LayoutHelper.createLinear(24, 24, 20, 0, 0, 0));
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView a = new TextView(this);
        a.setText(title);
        a.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        a.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        a.setSingleLine(true);
        a.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(a);
        if (!TextUtils.isEmpty(sub)) {
            TextView b = new TextView(this);
            b.setText(sub);
            b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            b.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            b.setMaxLines(2);
            b.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(b);
        }
        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, icon != 0 ? 20 : 21, 8, 21, 8));
        if (click != null) row.setOnClickListener(v -> click.run());
        if (longClick != null) row.setOnLongClickListener(v -> {
            longClick.run();
            return true;
        });
        (parent == null ? content : parent).addView(row);
        return row;
    }

    /** A switch row (Telegram TextCheckCell). */
    protected org.telegram.ui.Cells.TextCheckCell check(LinearLayout parent, String title, String sub, boolean on, Toggle toggle) {
        org.telegram.ui.Cells.TextCheckCell cell = new org.telegram.ui.Cells.TextCheckCell(this);
        if (sub == null) {
            cell.setTextAndCheck(title, on, true);
        } else {
            cell.setTextAndValueAndCheck(title, sub, on, true, true);
        }
        cell.setBackground(Theme.getSelectorDrawable(false));
        cell.setOnClickListener(v -> {
            boolean now = !cell.isChecked();
            cell.setChecked(now);
            toggle.set(now);
        });
        (parent == null ? content : parent).addView(cell);
        return cell;
    }

    public interface Toggle {
        void set(boolean on);
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;

/** Small view helpers shared by the AI settings screens (same look as Settings → Conuse). */
public final class Ui {

    private Ui() {
    }

    public static void setupActionBar(BaseFragment fragment, ActionBar actionBar, String title) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(title);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    fragment.finishFragment();
                }
            }
        });
    }

    /** A scroll view with a vertical content column; returns the column, view in out[0]. */
    public static LinearLayout scroll(Context context, View[] out) {
        ScrollView scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(24));
        scrollView.addView(content, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        out[0] = scrollView;
        return content;
    }

    public static LinearLayout card(Context context, LinearLayout parent) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(0, 0, 0, dp(6));
        if (com.conuse.look.AppStyle.isCrm()) {
            // CRM style: rounded white card with side margins (grouped list look)
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            bg.setCornerRadius(dp(14));
            card.setBackground(bg);
            card.setClipToOutline(true);
            parent.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 14, 16, 0));
        } else {
            card.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            parent.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));
        }
        return card;
    }

    public static TextView header(Context context, String text) {
        TextView header = new TextView(context);
        header.setText(text);
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        header.setPadding(dp(21), dp(14), dp(21), dp(8));
        return header;
    }

    public static TextView info(Context context, String text) {
        TextView info = new TextView(context);
        info.setText(text);
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        info.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText4));
        info.setPadding(dp(21), dp(10), dp(21), dp(2));
        return info;
    }

    public static TextView body(Context context, String text) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        t.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        t.setPadding(dp(21), dp(6), dp(21), dp(6));
        t.setTextIsSelectable(false);
        return t;
    }

    public static TextView small(Context context, String text, int color) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        t.setTextColor(color);
        t.setPadding(dp(21), dp(2), dp(21), dp(2));
        return t;
    }

    public static View row(Context context, String text, int icon, boolean divider, Runnable onClick) {
        TextCell cell = new TextCell(context);
        cell.setTextAndIcon(text, icon, divider);
        cell.setBackground(Theme.getSelectorDrawable(true));
        cell.setOnClickListener(v -> onClick.run());
        return cell;
    }

    public static View rowValue(Context context, String text, String value, int icon, boolean divider, Runnable onClick) {
        TextCell cell = new TextCell(context);
        cell.setTextAndValueAndIcon(text, value, icon, divider);
        cell.setBackground(Theme.getSelectorDrawable(true));
        cell.setOnClickListener(v -> onClick.run());
        return cell;
    }

    public interface Toggle {
        void set(boolean on);
    }

    public static TextCheckCell check(Context context, String text, String value, boolean checked, boolean divider, Toggle toggle) {
        TextCheckCell cell = new TextCheckCell(context);
        if (value == null) {
            cell.setTextAndCheck(text, checked, divider);
        } else {
            cell.setTextAndValueAndCheck(text, value, checked, true, divider);
        }
        cell.setBackground(Theme.getSelectorDrawable(true));
        cell.setOnClickListener(v -> {
            boolean on = !cell.isChecked();
            cell.setChecked(on);
            toggle.set(on);
        });
        return cell;
    }

    public static EditText edit(Context context, String hint, String value, boolean multiLine) {
        EditText e = new EditText(context);
        e.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        e.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        e.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        if (multiLine) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setGravity(Gravity.TOP | Gravity.START);
            e.setSingleLine(false);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT);
            e.setSingleLine(true);
        }
        return e;
    }

    /** A pill-shaped text button. */
    public static TextView button(Context context, String text, boolean primary, Runnable onClick) {
        TextView b = new TextView(context);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        b.setTypeface(AndroidUtilities.bold());
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        if (primary) {
            bg.setColor(accent);
            b.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText));
        } else {
            bg.setColor(0x00000000);
            bg.setStroke(dp(1), accent);
            b.setTextColor(accent);
        }
        b.setBackground(bg);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** A horizontal, wrapping-free row of buttons with small gaps. */
    public static LinearLayout buttonRow(Context context, TextView... buttons) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(17), dp(6), dp(17), dp(6));
        for (TextView b : buttons) {
            row.addView(b, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 4, 0, 4, 0));
        }
        return row;
    }

    public static String compact(long n) {
        if (n < 1000) {
            return String.valueOf(n);
        }
        if (n < 1_000_000) {
            return String.format(java.util.Locale.US, "%.1fk", n / 1000.0);
        }
        return String.format(java.util.Locale.US, "%.1fM", n / 1_000_000.0);
    }
}

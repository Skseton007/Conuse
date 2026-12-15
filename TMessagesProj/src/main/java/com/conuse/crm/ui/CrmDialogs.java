/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Locale;

/** Small dialogs for the CRM (Telegram's AlertDialog, frosted background on Android 12+). */
public final class CrmDialogs {

    public interface Text {
        void done(String value);
    }

    public interface Num {
        void done(int value);
    }

    public interface Index {
        void done(int index);
    }

    public interface Sale {
        void done(String course, double amount);
    }

    private CrmDialogs() {
    }

    public static EditText field(Context c, String hint, String value, boolean multi, boolean number) {
        EditText e = new EditText(c);
        e.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        e.setTextColor(CrmStyle.text());
        e.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setBackground(CrmStyle.round(CrmStyle.bg(), 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (number) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        } else if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setGravity(Gravity.TOP | Gravity.START);
            e.setMinLines(3);
            e.setMaxLines(8);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setSingleLine(true);
        }
        e.setSelection(e.getText().length());
        return e;
    }

    private static LinearLayout box(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(22), dp(6), dp(22), dp(4));
        return l;
    }

    public static void show(BaseFragment f, AlertDialog d) {
        CrmStyle.frost(d);
        if (f != null && f.getParentActivity() != null) {
            f.showDialog(d);
        } else {
            d.show();
        }
    }

    public static void input(BaseFragment f, String title, String info, String hint, String value, boolean multi, Text done) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        LinearLayout box = box(c);
        if (info != null && !info.isEmpty()) {
            box.addView(CrmStyle.label(c, info, 14, CrmStyle.text2(), false), LayoutHelper.createLinear(-1, -2, 0, 0, 0, 10));
        }
        EditText e = field(c, hint, value, multi, false);
        box.addView(e, LayoutHelper.createLinear(-1, -2));
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(LocaleController.getString(R.string.Save), (di, w) -> done.done(e.getText().toString()))
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create();
        show(f, d);
        AndroidUtilities.runOnUIThread(() -> {
            e.requestFocus();
            AndroidUtilities.showKeyboard(e);
        }, 250);
    }

    public static void number(BaseFragment f, String title, String info, int value, int min, int max, Num done) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        LinearLayout box = box(c);
        if (info != null && !info.isEmpty()) {
            box.addView(CrmStyle.label(c, info, 14, CrmStyle.text2(), false), LayoutHelper.createLinear(-1, -2, 0, 0, 0, 10));
        }
        EditText e = field(c, min + "–" + max, String.valueOf(value), false, true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(e, LayoutHelper.createLinear(-1, -2));
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(LocaleController.getString(R.string.Save), (di, w) -> {
                    try {
                        int v = Integer.parseInt(e.getText().toString().trim());
                        done.done(Math.max(min, Math.min(max, v)));
                    } catch (NumberFormatException ignore) {
                    }
                })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create();
        show(f, d);
    }

    /** "Purchased": which course and for how much. */
    public static void sale(BaseFragment f, String name, String course, Sale done) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        LinearLayout box = box(c);
        box.addView(CrmStyle.label(c, "Reminders to " + name + " stop for good. Which course was sold, and for how much?", 14, CrmStyle.text2(), false),
                LayoutHelper.createLinear(-1, -2, 0, 0, 0, 12));
        EditText ce = field(c, "Course name", course, false, false);
        box.addView(ce, LayoutHelper.createLinear(-1, -2, 0, 0, 0, 10));
        EditText ae = field(c, "Amount (₹)", "", false, true);
        box.addView(ae, LayoutHelper.createLinear(-1, -2));
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle("Mark as purchased")
                .setView(box)
                .setPositiveButton(LocaleController.getString(R.string.Save), (di, w) -> {
                    double amount = 0;
                    try {
                        amount = Double.parseDouble(ae.getText().toString().replace(",", "").trim());
                    } catch (NumberFormatException ignore) {
                    }
                    done.done(ce.getText().toString().trim(), amount);
                })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create();
        show(f, d);
    }

    public static void choose(BaseFragment f, String title, CharSequence[] items, Index done) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setItems(items, (di, w) -> done.done(w))
                .create();
        show(f, d);
    }

    public static void confirm(BaseFragment f, String title, String message, String yes, boolean danger, Runnable ok) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(yes, (di, w) -> ok.run())
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create();
        show(f, d);
        if (danger) {
            android.widget.TextView b = (android.widget.TextView) d.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            if (b != null) {
                b.setTextColor(CrmStyle.RED);
            }
        }
    }

    public static void info(BaseFragment f, String title, String message) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                .create();
        show(f, d);
    }

    public static String minutesToTime(int m) {
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    /** "21:00" → minutes, -1 if bad. */
    public static int parseTime(String s) {
        try {
            String[] p = s.trim().split("[:.]");
            int h = Integer.parseInt(p[0].trim());
            int m = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
            if (h < 0 || h > 24 || m < 0 || m > 59) {
                return -1;
            }
            return Math.min(24 * 60, h * 60 + m);
        } catch (Exception e) {
            return -1;
        }
    }
}

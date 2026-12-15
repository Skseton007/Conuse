/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.conuse.browser.engine.BrowserEngine;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/** Find in page: text field, "3/12" counter, previous/next, close. */
final class FindBar extends LinearLayout {

    private final EditText field;
    private final TextView counter;
    private BrowserEngine engine;

    FindBar(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        field = new EditText(context);
        field.setHint("Find in page");
        field.setSingleLine(true);
        field.setBackground(null);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        field.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        field.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                find(false);
            }
        });
        field.setOnEditorActionListener((v, id, e) -> {
            find(false);
            return true;
        });
        addView(field, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 12, 0, 0, 0));
        counter = new TextView(context);
        counter.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        counter.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        addView(counter, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 4, 0, 4, 0));
        addView(button(R.drawable.msg_arrow_back, 90, () -> find(true)), LayoutHelper.createLinear(40, 40));
        addView(button(R.drawable.msg_arrow_back, -90, () -> find(false)), LayoutHelper.createLinear(40, 40));
        addView(button(R.drawable.msg_close, 0, this::close), LayoutHelper.createLinear(40, 40, 0, 0, 4, 0));
    }

    private ImageView button(int res, float rotation, Runnable r) {
        ImageView v = new ImageView(getContext());
        v.setImageResource(res);
        v.setRotation(rotation);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
        v.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        v.setOnClickListener(x -> r.run());
        return v;
    }

    void open(BrowserEngine e) {
        engine = e;
        setVisibility(VISIBLE);
        field.setText("");
        counter.setText("");
        field.requestFocus();
        AndroidUtilities.showKeyboard(field);
    }

    void close() {
        if (getVisibility() != VISIBLE) {
            return;
        }
        AndroidUtilities.hideKeyboard(field);
        if (engine != null) {
            engine.clearFind();
        }
        engine = null;
        setVisibility(GONE);
    }

    private void find(boolean backwards) {
        if (engine == null) {
            return;
        }
        String q = field.getText().toString();
        engine.find(q, backwards, r -> counter.setText(q.isEmpty() ? "" : r[1] == 0 ? "0/0" : r[0] + "/" + r[1]));
    }
}

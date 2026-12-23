/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.data.Profiles;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.List;

/** History of the current profile: search, open, delete one (long-press), delete all. */
public class HistoryActivity extends ScreenActivity {

    private EditText search;
    private LinearLayout list;

    @Override
    protected String screenTitle() {
        return "History";
    }

    @Override
    protected void build() {
        if (actions.getChildCount() == 0) {
            addAction(R.drawable.msg_delete, this::clearAll);
        }
        search = new EditText(this);
        search.setHint("Search history");
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        search.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        search.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        search.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        search.setPadding(dp(21), dp(12), dp(21), dp(12));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                AndroidUtilities.cancelRunOnUIThread(typed);
                AndroidUtilities.runOnUIThread(typed, 250);
            }
        });
        content.addView(search, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        list = section(null);
        fill();
    }

    private static final int PAGE = 60;
    private int limit = PAGE;
    private String shownFor = "";
    private final Runnable typed = this::fill;

    private void fill() {
        AndroidUtilities.cancelRunOnUIThread(typed);
        list.removeAllViews();
        String q = search.getText().toString().trim();
        if (!q.equals(shownFor)) {
            shownFor = q;
            limit = PAGE;
        }
        List<BrowserDb.Page> rows = BrowserDb.get().history(Profiles.current(), q, limit);
        if (rows.isEmpty()) {
            info(list, q.isEmpty() ? "No history yet. Incognito tabs never appear here." : "Nothing found.");
            return;
        }
        for (BrowserDb.Page p : rows) {
            String when = DateUtils.getRelativeTimeSpanString(p.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString();
            row(list, p.label(), when + " · " + p.url, 0,
                    () -> {
                        BrowserHostActivity.open(this, p.url);
                        finish();
                    },
                    () -> new AlertDialog.Builder(this)
                            .setTitle(p.label())
                            .setItems(new CharSequence[]{"Open in new tab", "Copy link", "Delete"}, (d, which) -> {
                                if (which == 0) {
                                    BrowserHostActivity.open(this, p.url);
                                    finish();
                                } else if (which == 1) {
                                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("link", p.url));
                                } else {
                                    BrowserDb.get().deleteHistory(p.id);
                                    fill();
                                }
                            })
                            .show());
        }
        if (rows.size() >= limit) {
            row(list, "Show more", null, 0, () -> {
                limit += 2 * PAGE;
                fill();
            }, null);
        }
    }

    private void clearAll() {
        new AlertDialog.Builder(this)
                .setTitle("Delete all history?")
                .setMessage("All history of the profile \"" + Profiles.currentName() + "\" will be deleted. This can't be undone.")
                .setPositiveButton("Delete", (d, w) -> {
                    BrowserDb.get().clearHistory(Profiles.current());
                    fill();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

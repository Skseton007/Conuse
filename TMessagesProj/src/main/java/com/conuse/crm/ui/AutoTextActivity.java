/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.crm.CrmPrefs;
import com.conuse.crm.RichTg;
import com.conuse.crm.core.NameFill;
import com.conuse.crm.core.RichText;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.EditTextCaption;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Full-screen editor for an automatic message (welcome / busy reply) with Telegram's own
 * formatting: bold, italic, underline, strike, mono, quote, spoiler, link — from the buttons
 * under the text or from the menu on a selection. Saved as RichText markup in prefs.
 */
public class AutoTextActivity extends BaseFragment {

    public static final String WELCOME = "welcome", BUSY = "busy";

    private static final int SAVE = 1;
    private static final int TELEGRAM_MAX = 4096;

    private final String which;
    private final Runnable onSaved;
    private EditTextCaption edit;
    private String startMarkup = "";

    public AutoTextActivity(String which, Runnable onSaved) {
        this.which = BUSY.equals(which) ? BUSY : WELCOME;
        this.onSaved = onSaved;
    }

    private boolean welcome() {
        return WELCOME.equals(which);
    }

    private String savedMarkup() {
        return welcome() ? CrmPrefs.welcomeRich() : CrmPrefs.busyRich();
    }

    @Override
    public View createView(Context c) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(welcome() ? "Welcome message" : "Busy auto-reply");
        actionBar.setBackgroundColor(CrmStyle.bg());
        actionBar.setItemsColor(CrmStyle.text(), false);
        actionBar.setTitleColor(CrmStyle.text());
        actionBar.setCastShadows(false);
        actionBar.createMenu().addItem(SAVE, R.drawable.ic_ab_done);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    leave();
                } else if (id == SAVE) {
                    save();
                }
            }
        });

        ScrollView sv = new ScrollView(c);
        sv.setBackgroundColor(CrmStyle.bg());
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, dp(40));
        sv.addView(col);

        col.addView(CrmStyle.groupHeader(c, welcome() ? "Sent to a first message, and again after 7 days of silence" : "Sent in your busy hours, once per person"));
        LinearLayout box = CrmStyle.group(c, col);
        edit = new EditTextCaption(c, null) {
            @Override
            protected void extendActionMode(ActionMode actionMode, Menu menu) {
                if (getSelectionEnd() > getSelectionStart()) {
                    ChatActivity.fillActionModeMenu(menu, null, true, true); // Quote, Spoiler, Bold, Italic, Mono, Strike, Underline, Link, Regular
                }
            }
        };
        edit.setAllowTextEntitiesIntersection(true);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        edit.setTextColor(CrmStyle.text());
        edit.setHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        edit.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        edit.setHint("Write your message…");
        edit.setCursorColor(CrmStyle.accent());
        edit.setCursorSize(dp(20));
        edit.setCursorWidth(1.5f);
        edit.setBackground(null);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        edit.setSingleLine(false);
        edit.setMinLines(7);
        edit.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.addView(edit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        box.addView(CrmStyle.hairline(c, 0));
        box.addView(formatBar(c), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        col.addView(CrmStyle.footnote(c, "Select words, then tap a style above (the same styles are in the menu that opens on a selection). "
                + "You can also type **bold**, __italic__, `mono`, ~~strike~~, ||spoiler||. {name} = first name, {fullname} = full name."));

        col.addView(CrmStyle.groupHeader(c, "Check before saving"));
        LinearLayout tg = CrmStyle.group(c, col);
        tg.addView(CrmStyle.row(c, R.drawable.msg_saved, CrmStyle.BLUE, "Send a test to my Saved Messages", "Exactly as a customer will get it, with your own name", null, this::sendTest));
        tg.addView(CrmStyle.hairline(c, 56));
        tg.addView(CrmStyle.row(c, R.drawable.msg_reset, CrmStyle.RED, "Reset to the default text", null, null, () ->
                CrmDialogs.confirm(this, "Reset text?", "Your text is replaced by the default one.", "Reset", true, () -> {
                    CrmPrefs.putRich(which, "");
                    startMarkup = savedMarkup();
                    setEditor(startMarkup);
                    if (onSaved != null) {
                        onSaved.run();
                    }
                })));

        TextView save = CrmStyle.bigButton(c, "Save", 0, this::save);
        col.addView(save, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50, 16, 20, 16, 0));

        startMarkup = savedMarkup();
        setEditor(startMarkup);
        fragmentView = sv;
        return fragmentView;
    }

    private void setEditor(String markup) {
        edit.setText(RichTg.toEditor(markup, edit.getPaint().getFontMetricsInt()));
        edit.setSelection(edit.length());
    }

    private View formatBar(Context c) {
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(10), dp(8), dp(10), dp(10));
        hs.addView(bar);
        addStyle(bar, "B", Typeface.DEFAULT_BOLD, () -> edit.makeSelectedBold());
        addStyle(bar, "I", Typeface.create(Typeface.DEFAULT, Typeface.ITALIC), () -> edit.makeSelectedItalic());
        addStyle(bar, "U", null, () -> edit.makeSelectedUnderline());
        addStyle(bar, "S", null, () -> edit.makeSelectedStrike());
        addStyle(bar, "Mono", Typeface.MONOSPACE, () -> edit.makeSelectedMono());
        addStyle(bar, "❝ Quote", null, () -> edit.makeSelectedQuote());
        addStyle(bar, "Spoiler", null, () -> edit.makeSelectedSpoiler());
        addStyle(bar, "🔗 Link", null, () -> edit.makeSelectedUrl());
        addStyle(bar, "Clear", null, () -> edit.makeSelectedRegular());
        return hs;
    }

    private void addStyle(LinearLayout bar, String label, Typeface tf, Runnable apply) {
        TextView chip = CrmStyle.chip(bar.getContext(), label, false, 0);
        if (tf != null) {
            chip.setTypeface(tf);
        }
        if ("U".equals(label)) {
            chip.setPaintFlags(chip.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        } else if ("S".equals(label)) {
            chip.setPaintFlags(chip.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        }
        chip.setMinWidth(dp(44));
        chip.setFocusable(false);
        chip.setOnClickListener(v -> {
            if (edit.getSelectionEnd() <= edit.getSelectionStart()) {
                toast("Select some words first, then tap " + label.replace("❝ ", "").replace("🔗 ", ""));
                return;
            }
            apply.run();
            // like Telegram's own menu: the selection ends and its toolbar closes (a toolbar left open kept catching taps)
            int end = Math.min(edit.length(), Math.max(edit.getSelectionStart(), edit.getSelectionEnd()));
            edit.setSelection(end);
            edit.hideActionMode();
        });
        bar.addView(chip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 8, 0));
    }

    private String currentMarkup() {
        return RichTg.fromEditor(currentAccount, edit.getText());
    }

    private void save() {
        String m = currentMarkup();
        int len = RichText.plain(m).length();
        if (len > TELEGRAM_MAX) {
            toast("Too long: " + len + " characters, Telegram allows " + TELEGRAM_MAX);
            return;
        }
        CrmPrefs.putRich(which, m);
        startMarkup = savedMarkup();
        AndroidUtilities.hideKeyboard(edit);
        if (onSaved != null) {
            onSaved.run();
        }
        toast(RichText.plain(m).trim().isEmpty() ? "Empty: the default text is used" : "Saved");
        finishFragment();
    }

    private void sendTest() {
        String m = currentMarkup();
        if (RichText.plain(m).trim().isEmpty()) {
            toast("Write a message first");
            return;
        }
        UserConfig uc = UserConfig.getInstance(currentAccount);
        TLRPC.User me = uc.getCurrentUser();
        String first = me != null && me.first_name != null ? me.first_name : "";
        String full = me == null ? "" : (first + (me.last_name != null ? " " + me.last_name : "")).trim();
        RichTg.send(currentAccount, uc.getClientUserId(), RichText.parse(NameFill.fill(m, first, full, "")));
        toast("Sent to your Saved Messages");
    }

    private boolean changed() {
        return edit != null && !currentMarkup().equals(RichText.trim(startMarkup));
    }

    private void leave() {
        if (changed()) {
            CrmDialogs.confirm(this, "Discard changes?", "Your changes to this message are not saved.", "Discard", true, this::finishFragment);
        } else {
            finishFragment();
        }
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (changed()) {
            if (invoked) {
                leave();
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    private void toast(String s) {
        Context c = getParentActivity();
        if (c != null) {
            Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
        }
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import com.conuse.ui.Ui;
import android.content.Context;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.conuse.ai.NeedsYou;
import com.conuse.ai.NewUsers;

import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

import java.util.List;

/** Two simple lists: chats marked "Needs you", and today's new users with what the AI replied. */
public class AiWatchActivity extends BaseFragment {

    public static final int MODE_NEEDS_YOU = 0;
    public static final int MODE_NEW_USERS = 1;

    private final int mode;
    private LinearLayout content;

    public AiWatchActivity(int mode) {
        this.mode = mode;
    }

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(mode == MODE_NEEDS_YOU ? R.string.conuse_ai_needs_you : R.string.conuse_ai_new_users));
        View[] root = new View[1];
        content = Ui.scroll(context, root);
        fragmentView = root[0];
        build(context);
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (content != null && getParentActivity() != null) {
            build(getParentActivity());
        }
    }

    private String name(int account, long userId, String fallback) {
        TLRPC.User u = MessagesController.getInstance(account).getUser(userId);
        String n = u == null ? fallback : UserObject.getUserName(u);
        if (account != UserConfig.selectedAccount) {
            TLRPC.User me = UserConfig.getInstance(account).getCurrentUser();
            if (me != null) {
                n += "  (" + UserObject.getFirstName(me) + ")";
            }
        }
        return n;
    }

    private void open(int account, long userId) {
        Bundle args = new Bundle();
        args.putLong("user_id", userId);
        if (account != org.telegram.messenger.UserConfig.selectedAccount) {
            org.telegram.ui.LaunchActivity main = org.telegram.ui.LaunchActivity.instance;
            if (main == null || !org.telegram.messenger.UserConfig.isValidAccount(account)) {
                return;
            }
            main.switchToAccount(account, true); // the chat belongs to another ID: open that ID first
            org.telegram.ui.ActionBar.BaseFragment last = org.telegram.ui.LaunchActivity.getSafeLastFragment();
            if (last != null) {
                last.presentFragment(new ChatActivity(args));
            }
            return;
        }
        presentFragment(new ChatActivity(args));
    }

    private void build(Context context) {
        content.removeAllViews();
        int gray = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        if (mode == MODE_NEEDS_YOU) {
            List<NeedsYou.Flag> flags = NeedsYou.all();
            if (flags.isEmpty()) {
                content.addView(Ui.info(context, context.getString(R.string.conuse_ai_needs_you_empty)));
                return;
            }
            LinearLayout card = Ui.card(context, content);
            for (NeedsYou.Flag f : flags) {
                String time = DateFormat.getTimeFormat(context).format(f.time);
                TextView row = Ui.body(context, name(f.account, f.userId, String.valueOf(f.userId)) + "\n" + f.reason.label + " · " + time
                        + (f.detail.isEmpty() ? "" : "\n“" + clip(f.detail) + "”"));
                row.setBackground(Theme.getSelectorDrawable(true));
                row.setOnClickListener(v -> open(f.account, f.userId));
                card.addView(row);
            }
            content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ai_clear_all), false, () -> {
                NeedsYou.clearAll();
                build(context);
            })));
        } else {
            List<NewUsers.Entry> list = NewUsers.today();
            if (list.isEmpty()) {
                content.addView(Ui.info(context, context.getString(R.string.conuse_ai_new_users_empty)));
                return;
            }
            LinearLayout card = Ui.card(context, content);
            for (NewUsers.Entry e : list) {
                String time = DateFormat.getTimeFormat(context).format(e.time);
                String reply = e.reply.isEmpty() ? context.getString(R.string.conuse_ai_new_users_noreply)
                        : context.getString(R.string.conuse_ai_new_users_reply, clip(e.reply));
                TextView row = Ui.body(context, name(e.account, e.userId, e.name) + " · " + time);
                row.setBackground(Theme.getSelectorDrawable(true));
                row.setOnClickListener(v -> open(e.account, e.userId));
                card.addView(row);
                card.addView(Ui.small(context, reply, gray));
            }
        }
    }

    private static String clip(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }
}

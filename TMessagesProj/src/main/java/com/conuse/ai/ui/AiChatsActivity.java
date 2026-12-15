/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import com.conuse.ui.Ui;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import com.conuse.ai.AiSettings;
import com.conuse.ai.NeedsYou;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;
import java.util.List;

/** Per-chat auto-reply switch, block list and paused chats (for the account that is open now). */
public class AiChatsActivity extends BaseFragment {

    private static final int MAX_CHATS = 200;
    private LinearLayout content;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ai_chats_title));
        View[] root = new View[1];
        content = Ui.scroll(context, root);
        fragmentView = root[0];
        build(context);
        return fragmentView;
    }

    private List<TLRPC.User> users() {
        MessagesController mc = getMessagesController();
        long self = UserConfig.getInstance(currentAccount).getClientUserId();
        List<TLRPC.User> out = new ArrayList<>();
        for (TLRPC.Dialog d : new ArrayList<>(mc.getAllDialogs())) {
            if (!DialogObject.isUserDialog(d.id) || d.id == self || UserObject.isService(d.id)) {
                continue;
            }
            TLRPC.User u = mc.getUser(d.id);
            if (u != null && !u.bot && !UserObject.isDeleted(u)) {
                out.add(u);
            }
            if (out.size() >= MAX_CHATS) {
                break;
            }
        }
        return out;
    }

    private String stateOf(Context context, long userId) {
        if (AiSettings.isBlocked(currentAccount, userId)) {
            return context.getString(R.string.conuse_ai_state_blocked);
        }
        if (!AiSettings.isChatEnabled(currentAccount, userId)) {
            return context.getString(R.string.conuse_ai_state_off);
        }
        if (AiSettings.isPaused(currentAccount, userId, System.currentTimeMillis())) {
            return context.getString(R.string.conuse_ai_state_paused);
        }
        return context.getString(R.string.conuse_ai_state_on) + " · " + consentLabel(currentAccount, userId);
    }

    /** The person's answer to the AI consent message. */
    public static String consentLabel(int account, long userId) {
        switch (com.conuse.ai.AiConsent.state(account, userId)) {
            case com.conuse.ai.core.Consent.YES:
                return "AI allowed";
            case com.conuse.ai.core.Consent.NO:
                return "said no to AI";
            case com.conuse.ai.AiConsent.ASKED:
                return "consent asked";
            default:
                return "consent not asked yet";
        }
    }

    private void build(Context context) {
        content.removeAllViews();
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_chats_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_blocked_count, AiSettings.blockedKeys().size())));
        LinearLayout card = Ui.card(context, content);
        List<TLRPC.User> users = users();
        if (users.isEmpty()) {
            card.addView(Ui.small(context, context.getString(R.string.conuse_ai_no_chats), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
            return;
        }
        for (TLRPC.User u : users) {
            String state = stateOf(context, u.id);
            NeedsYou.Flag flag = NeedsYou.get(currentAccount, u.id);
            if (flag != null) {
                state += " · " + context.getString(R.string.conuse_ai_needs_you);
            }
            card.addView(Ui.rowValue(context, UserObject.getUserName(u), state, R.drawable.msg_contacts, true, () -> options(context, u)));
        }
    }

    private void options(Context context, TLRPC.User u) {
        long id = u.id;
        boolean blocked = AiSettings.isBlocked(currentAccount, id);
        boolean enabled = AiSettings.isChatEnabled(currentAccount, id);
        boolean paused = AiSettings.isPaused(currentAccount, id, System.currentTimeMillis());
        List<CharSequence> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        items.add(context.getString(enabled ? R.string.conuse_ai_turn_off_chat : R.string.conuse_ai_turn_on_chat));
        actions.add(() -> AiSettings.setChatEnabled(currentAccount, id, !enabled));
        items.add(context.getString(blocked ? R.string.conuse_ai_unblock : R.string.conuse_ai_block));
        actions.add(() -> AiSettings.setBlocked(currentAccount, id, !blocked));
        if (paused) {
            items.add(context.getString(R.string.conuse_ai_resume));
            actions.add(() -> AiSettings.resume(currentAccount, id));
        }
        if (com.conuse.ai.AiConsent.state(currentAccount, id) != com.conuse.ai.core.Consent.NONE) {
            items.add("Reset AI consent (" + consentLabel(currentAccount, id) + ") — ask again next time");
            actions.add(() -> com.conuse.ai.AiConsent.set(currentAccount, id, com.conuse.ai.core.Consent.NONE));
        }
        items.add(context.getString(R.string.conuse_ai_open_chat));
        actions.add(() -> {
            Bundle args = new Bundle();
            args.putLong("user_id", id);
            presentFragment(new ChatActivity(args));
        });
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(UserObject.getUserName(u));
        b.setItems(items.toArray(new CharSequence[0]), (d, which) -> {
            actions.get(which).run();
            build(context);
        });
        showDialog(b.create());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (content != null && getParentActivity() != null) {
            build(getParentActivity());
        }
    }
}

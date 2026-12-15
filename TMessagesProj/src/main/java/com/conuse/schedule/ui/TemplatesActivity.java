/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule.ui;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.schedule.Sender;
import com.conuse.schedule.Templates;
import com.conuse.ui.Ui;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

import java.util.List;

/**
 * Quick replies / templates. Tap one to send it to any chat; long-press (or the menu) to edit or
 * delete. When opened from a chat ({@code targetDialog} set), one tap sends it there.
 */
public class TemplatesActivity extends BaseFragment {

    private final long targetDialog;
    private final MessageObject replyToMsg;
    private final MessageObject replyToTopMsg;
    private final ChatActivity.ReplyQuote replyQuote;
    private final Runnable onSent;
    private LinearLayout list;

    public TemplatesActivity() {
        this(0);
    }

    public TemplatesActivity(long targetDialog) {
        this(targetDialog, null, null, null, null);
    }

    public TemplatesActivity(long targetDialog, MessageObject replyToMsg, MessageObject replyToTopMsg,
            ChatActivity.ReplyQuote replyQuote, Runnable onSent) {
        this.targetDialog = targetDialog;
        this.replyToMsg = replyToMsg;
        this.replyToTopMsg = replyToTopMsg;
        this.replyQuote = replyQuote;
        this.onSent = onSent;
    }

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_tpl_title));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];
        content.addView(Ui.info(context, context.getString(targetDialog != 0 ? R.string.conuse_tpl_info_chat : R.string.conuse_tpl_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_tpl_info_hinglish)));
        list = Ui.card(context, content);
        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_tpl_new), true,
                () -> presentFragment(new TemplateEditActivity(0)))));
        build(context);
        return fragmentView;
    }

    private void build(Context context) {
        list.removeAllViews();
        list.addView(Ui.header(context, context.getString(R.string.conuse_tpl_saved)));
        List<Templates.Template> all = Templates.list();
        if (all.isEmpty()) {
            list.addView(Ui.small(context, context.getString(R.string.conuse_tpl_empty), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
            return;
        }
        for (int i = 0; i < all.size(); i++) {
            Templates.Template t = all.get(i);
            String value = t.hasFile() ? (t.photo ? "📷" : "📎") : "";
            View row = Ui.rowValue(context, t.label(), value, R.drawable.msg_saved, i < all.size() - 1, () -> onTap(context, t));
            row.setOnLongClickListener(v -> {
                options(context, t);
                return true;
            });
            list.addView(row);
        }
    }

    private void onTap(Context context, Templates.Template t) {
        if (targetDialog != 0) {
            if (Sender.send(currentAccount, targetDialog, t.text, t, 0, replyToMsg, replyToTopMsg, replyQuote)) {
                if (onSent != null) {
                    onSent.run();
                }
                Toast.makeText(context, context.getString(R.string.conuse_tpl_sent), Toast.LENGTH_SHORT).show();
            }
            finishFragment();
            return;
        }
        options(context, t);
    }

    private void options(Context context, Templates.Template t) {
        CharSequence[] items = {
                context.getString(R.string.conuse_tpl_send_to),
                context.getString(R.string.conuse_tpl_edit),
                context.getString(R.string.conuse_tpl_delete)};
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(t.label());
        b.setItems(items, (d, which) -> {
            if (which == 0) {
                ChatPicker.pick(this, (dialogId, title) -> {
                    Sender.sendTemplate(currentAccount, dialogId, t, 0);
                    Toast.makeText(context, context.getString(R.string.conuse_tpl_sent_to, title), Toast.LENGTH_SHORT).show();
                });
            } else if (which == 1) {
                presentFragment(new TemplateEditActivity(t.id));
            } else {
                Templates.delete(t.id);
                build(context);
            }
        });
        showDialog(b.create());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (list != null && getParentActivity() != null) {
            build(getParentActivity());
        }
    }
}

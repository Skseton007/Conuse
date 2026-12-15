/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.channels.AdminChats;
import com.conuse.channels.CopyPostsJob;
import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import java.util.List;

/** Copy whole posts from one of your channels/groups to another, without "Forwarded from". */
public class CopyPostsActivity extends BaseFragment {

    private long sourceId;
    private long targetId;
    private int mode = CopyPostsJob.MODE_ALL;
    private LinearLayout chatsCard;
    private LinearLayout rangeCard;
    private EditText number;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ch_copy));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];

        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_copy_info)));
        chatsCard = Ui.card(context, content);
        rangeCard = Ui.card(context, content);
        build(context);
        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ch_preview), true, this::preview)));
        return fragmentView;
    }

    private String titleOf(long id, Context c) {
        AdminChats.Entry e = id == 0 ? null : AdminChats.find(currentAccount, id);
        return e == null ? c.getString(R.string.conuse_ch_choose) : e.title;
    }

    private void build(Context context) {
        chatsCard.removeAllViews();
        chatsCard.addView(Ui.header(context, context.getString(R.string.conuse_ch_copy_chats)));
        chatsCard.addView(Ui.rowValue(context, context.getString(R.string.conuse_ch_from), titleOf(sourceId, context), R.drawable.msg_channel, true,
                () -> pick(context, true)));
        chatsCard.addView(Ui.rowValue(context, context.getString(R.string.conuse_ch_to), titleOf(targetId, context), R.drawable.msg_channel, true,
                () -> pick(context, false)));
        chatsCard.addView(Ui.row(context, context.getString(R.string.conuse_ch_load_all), R.drawable.msg_retry, false,
                () -> AdminChats.loadAll(currentAccount, () -> {
                    if (getParentActivity() != null) {
                        build(context);
                    }
                })));

        String text = number == null ? "" : number.getText().toString();
        rangeCard.removeAllViews();
        rangeCard.addView(Ui.header(context, context.getString(R.string.conuse_ch_range)));
        rangeCard.addView(Ui.check(context, context.getString(R.string.conuse_ch_range_all), null, mode == CopyPostsJob.MODE_ALL, true, on -> setMode(context, CopyPostsJob.MODE_ALL)));
        rangeCard.addView(Ui.check(context, context.getString(R.string.conuse_ch_range_last), null, mode == CopyPostsJob.MODE_LAST, true, on -> setMode(context, CopyPostsJob.MODE_LAST)));
        rangeCard.addView(Ui.check(context, context.getString(R.string.conuse_ch_range_from), null, mode == CopyPostsJob.MODE_FROM_ID, mode != CopyPostsJob.MODE_ALL, on -> setMode(context, CopyPostsJob.MODE_FROM_ID)));
        number = Ui.edit(context, context.getString(mode == CopyPostsJob.MODE_LAST ? R.string.conuse_ch_range_last_hint : R.string.conuse_ch_range_from_hint), text, false);
        number.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (mode != CopyPostsJob.MODE_ALL) {
            rangeCard.addView(number, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));
        }
    }

    private void setMode(Context context, int m) {
        mode = m;
        build(context);
    }

    private void pick(Context context, boolean source) {
        List<AdminChats.Entry> list = AdminChats.list(currentAccount);
        if (list.isEmpty()) {
            JobUi.alert(this, context.getString(R.string.conuse_ch_copy), context.getString(R.string.conuse_ch_no_admin_chats));
            return;
        }
        CharSequence[] names = new CharSequence[list.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = list.get(i).title + "  ·  " + list.get(i).kindLabel();
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(source ? R.string.conuse_ch_from : R.string.conuse_ch_to));
        b.setItems(names, (d, which) -> {
            if (source) {
                sourceId = list.get(which).chatId;
            } else {
                targetId = list.get(which).chatId;
            }
            build(context);
        });
        showDialog(b.create());
    }

    private void preview() {
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        if (sourceId == 0 || targetId == 0) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_copy), c.getString(R.string.conuse_ch_need_source_target));
            return;
        }
        int value = 0;
        if (mode != CopyPostsJob.MODE_ALL) {
            String text = number.getText().toString().replaceAll("[^0-9]", "");
            try {
                value = Integer.parseInt(text);
            } catch (NumberFormatException ignore) {
            }
            if (value <= 0) {
                JobUi.alert(this, c.getString(R.string.conuse_ch_copy), c.getString(R.string.conuse_ch_need_number));
                return;
            }
        }
        JobUi.previewAndStart(this, new CopyPostsJob(currentAccount, sourceId, targetId, mode, value, 0), this::finishFragment);
    }
}

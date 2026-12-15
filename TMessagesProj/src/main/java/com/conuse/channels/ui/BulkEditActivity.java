/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.channels.AdminChats;
import com.conuse.channels.BulkEditJob;
import com.conuse.channels.core.TextEdit;
import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

/** Bulk edit posts: find and replace (word or @username) and/or add a footer, in the picked chats. */
public class BulkEditActivity extends BaseFragment {

    private final ChatChecklist checklist = new ChatChecklist();
    private final TextEdit.Options options = new TextEdit.Options();
    private LinearLayout chatsCard;
    private EditText find;
    private EditText replace;
    private EditText footer;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ch_bulk_edit));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];

        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_bulk_edit_info)));

        LinearLayout what = Ui.card(context, content);
        what.addView(Ui.header(context, context.getString(R.string.conuse_ch_replace_header)));
        find = Ui.edit(context, context.getString(R.string.conuse_ch_find_hint), "", false);
        what.addView(find, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));
        replace = Ui.edit(context, context.getString(R.string.conuse_ch_replace_hint), "", false);
        what.addView(replace, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));
        what.addView(Ui.check(context, context.getString(R.string.conuse_ch_whole_word), null, options.wholeWord, true, on -> options.wholeWord = on));
        what.addView(Ui.check(context, context.getString(R.string.conuse_ch_match_case), null, options.matchCase, false, on -> options.matchCase = on));

        LinearLayout foot = Ui.card(context, content);
        foot.addView(Ui.header(context, context.getString(R.string.conuse_ch_footer_header)));
        footer = Ui.edit(context, context.getString(R.string.conuse_ch_footer_hint), "", true);
        foot.addView(footer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));

        LinearLayout pickHeader = Ui.card(context, content);
        pickHeader.addView(Ui.header(context, context.getString(R.string.conuse_ch_pick_chats)));
        pickHeader.addView(Ui.row(context, context.getString(R.string.conuse_ch_load_all), R.drawable.msg_retry, false, () -> {
            AdminChats.loadAll(currentAccount, () -> buildChats(context));
        }));
        chatsCard = Ui.card(context, content);
        buildChats(context);

        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ch_preview), true, this::preview)));
        return fragmentView;
    }

    private void buildChats(Context context) {
        if (getParentActivity() == null) {
            return;
        }
        List<ChatChecklist.Item> items = new ArrayList<>();
        for (AdminChats.Entry e : AdminChats.list(currentAccount)) {
            String sub = e.kindLabel() + (e.channel && !e.canEditAllPosts() ? " · no edit right" : !e.channel ? " · your messages only" : "");
            items.add(new ChatChecklist.Item(e.chatId, e.title, sub));
        }
        checklist.build(context, chatsCard, items, context.getString(R.string.conuse_ch_no_admin_chats));
    }

    private void preview() {
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        options.find = find.getText().toString();
        options.replace = replace.getText().toString();
        options.footer = footer.getText().toString();
        if (options.find.trim().isEmpty() && options.footer.trim().isEmpty()) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_bulk_edit), c.getString(R.string.conuse_ch_need_find_or_footer));
            return;
        }
        if (checklist.selected.isEmpty()) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_bulk_edit), c.getString(R.string.conuse_ch_need_chats));
            return;
        }
        TextEdit.Options o = new TextEdit.Options();
        o.find = options.find;
        o.replace = options.replace;
        o.matchCase = options.matchCase;
        o.wholeWord = options.wholeWord;
        o.footer = options.footer;
        JobUi.previewAndStart(this, new BulkEditJob(currentAccount, checklist.ids(), o), this::finishFragment);
    }
}

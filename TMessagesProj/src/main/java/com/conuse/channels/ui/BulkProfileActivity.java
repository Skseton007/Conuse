/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.channels.AdminChats;
import com.conuse.channels.ProfileJob;
import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

/** Same name, description and/or photo for many channels and groups at once. */
public class BulkProfileActivity extends PhotoToolActivity {

    private final ChatChecklist checklist = new ChatChecklist();
    private LinearLayout chatsCard;
    private LinearLayout photoCard;
    private EditText title;
    private EditText about;
    private boolean changeAbout;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ch_profile));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];

        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_profile_info)));

        LinearLayout what = Ui.card(context, content);
        what.addView(Ui.header(context, context.getString(R.string.conuse_ch_new_values)));
        title = Ui.edit(context, context.getString(R.string.conuse_ch_new_name_hint), "", false);
        what.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));
        TextCheckCell aboutCheck = Ui.check(context, context.getString(R.string.conuse_ch_change_about), null, false, false, on -> changeAbout = on);
        what.addView(aboutCheck);
        about = Ui.edit(context, context.getString(R.string.conuse_ch_new_about_hint), "", true);
        what.addView(about, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));

        photoCard = Ui.card(context, content);
        onPhotoChanged();

        LinearLayout pickHeader = Ui.card(context, content);
        pickHeader.addView(Ui.header(context, context.getString(R.string.conuse_ch_pick_chats)));
        pickHeader.addView(Ui.row(context, context.getString(R.string.conuse_ch_load_all), R.drawable.msg_retry, false,
                () -> AdminChats.loadAll(currentAccount, () -> buildChats(context))));
        chatsCard = Ui.card(context, content);
        buildChats(context);

        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ch_preview), true, this::preview)));
        return fragmentView;
    }

    @Override
    protected void onPhotoChanged() {
        Context context = getParentActivity();
        if (context == null || photoCard == null) {
            return;
        }
        photoCard.removeAllViews();
        photoCard.addView(Ui.header(context, context.getString(R.string.conuse_ch_photo_header)));
        String state = uploading ? context.getString(R.string.conuse_ch_photo_uploading)
                : photo != null ? context.getString(R.string.conuse_ch_photo_ready) : context.getString(R.string.conuse_ch_photo_none);
        photoCard.addView(Ui.rowValue(context, context.getString(R.string.conuse_ch_pick_photo), state, R.drawable.msg_addphoto, photo != null, this::pickPhoto));
        if (photo != null) {
            photoCard.addView(Ui.row(context, context.getString(R.string.conuse_ch_photo_clear), R.drawable.msg_delete, false, () -> {
                photo = null;
                onPhotoChanged();
            }));
        }
    }

    private void buildChats(Context context) {
        if (getParentActivity() == null) {
            return;
        }
        List<ChatChecklist.Item> items = new ArrayList<>();
        for (AdminChats.Entry e : AdminChats.list(currentAccount)) {
            items.add(new ChatChecklist.Item(e.chatId, e.title, e.kindLabel() + (e.canChangeInfo() ? "" : " · no \"change info\" right")));
        }
        checklist.build(context, chatsCard, items, context.getString(R.string.conuse_ch_no_admin_chats));
    }

    private void preview() {
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        if (uploading) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_profile), c.getString(R.string.conuse_ch_photo_uploading));
            return;
        }
        String t = title.getText().toString().trim();
        String a = changeAbout ? about.getText().toString() : null;
        if (t.isEmpty() && a == null && photo == null) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_profile), c.getString(R.string.conuse_ch_need_change));
            return;
        }
        if (checklist.selected.isEmpty()) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_profile), c.getString(R.string.conuse_ch_need_chats));
            return;
        }
        JobUi.previewAndStart(this, new ProfileJob(currentAccount, checklist.ids(), t, a, photo, photo != null), this::finishFragment);
    }
}

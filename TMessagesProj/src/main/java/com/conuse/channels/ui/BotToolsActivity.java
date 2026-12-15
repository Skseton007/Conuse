/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.channels.BotJob;
import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

/** Name, bio, description and picture of the bots this account owns (owner API, no BotFather chat, no token). */
public class BotToolsActivity extends PhotoToolActivity {

    private final ChatChecklist checklist = new ChatChecklist();
    private LinearLayout botsCard;
    private LinearLayout photoCard;
    private EditText name;
    private EditText about;
    private EditText description;
    private boolean changeAbout;
    private boolean changeDescription;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ch_bots));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];

        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_bots_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_bots_info_hinglish)));

        LinearLayout what = Ui.card(context, content);
        what.addView(Ui.header(context, context.getString(R.string.conuse_ch_new_values)));
        name = Ui.edit(context, context.getString(R.string.conuse_ch_bot_name_hint), "", false);
        what.addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));
        what.addView(Ui.check(context, context.getString(R.string.conuse_ch_change_bot_about), null, false, false, on -> changeAbout = on));
        about = Ui.edit(context, context.getString(R.string.conuse_ch_bot_about_hint), "", true);
        what.addView(about, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));
        what.addView(Ui.check(context, context.getString(R.string.conuse_ch_change_bot_desc), null, false, false, on -> changeDescription = on));
        description = Ui.edit(context, context.getString(R.string.conuse_ch_bot_desc_hint), "", true);
        what.addView(description, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));

        photoCard = Ui.card(context, content);
        onPhotoChanged();

        LinearLayout header = Ui.card(context, content);
        header.addView(Ui.header(context, context.getString(R.string.conuse_ch_pick_bots)));
        botsCard = Ui.card(context, content);
        botsCard.addView(Ui.small(context, context.getString(R.string.conuse_ch_loading), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        BotJob.loadBots(currentAccount, (bots, error) -> buildBots(context, bots, error));

        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ch_preview), true, this::preview)));
        return fragmentView;
    }

    private void buildBots(Context context, List<TLRPC.User> bots, String error) {
        if (getParentActivity() == null) {
            return;
        }
        List<ChatChecklist.Item> items = new ArrayList<>();
        for (TLRPC.User u : bots) {
            items.add(new ChatChecklist.Item(u.id, UserObject.getUserName(u), u.username == null ? "" : "@" + u.username));
        }
        checklist.build(context, botsCard, items, error != null ? error : context.getString(R.string.conuse_ch_no_bots));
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

    private void preview() {
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        if (uploading) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_bots), c.getString(R.string.conuse_ch_photo_uploading));
            return;
        }
        String n = name.getText().toString().trim();
        String a = changeAbout ? about.getText().toString() : null;
        String d = changeDescription ? description.getText().toString() : null;
        if (n.isEmpty() && a == null && d == null && photo == null) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_bots), c.getString(R.string.conuse_ch_need_change));
            return;
        }
        if (checklist.selected.isEmpty()) {
            JobUi.alert(this, c.getString(R.string.conuse_ch_bots), c.getString(R.string.conuse_ch_need_bots));
            return;
        }
        JobUi.previewAndStart(this, new BotJob(currentAccount, checklist.ids(), n, a, d, photo, photo != null), this::finishFragment);
    }
}

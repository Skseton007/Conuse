/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule.ui;

import android.os.Bundle;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.DialogsActivity;

/** Opens Telegram's own chat picker and returns one chat. */
public final class ChatPicker {

    public interface Picked {
        void run(long dialogId, String title);
    }

    private ChatPicker() {
    }

    public static void pick(BaseFragment from, Picked picked) {
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
        args.putBoolean("allowSwitchAccount", false);
        DialogsActivity fragment = new DialogsActivity(args);
        fragment.setDelegate((f, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids == null || dids.isEmpty()) {
                return false;
            }
            long id = dids.get(0).dialogId;
            picked.run(id, titleOf(from.getCurrentAccount(), id));
            f.finishFragment();
            return true;
        });
        from.presentFragment(fragment);
    }

    public static String titleOf(int account, long dialogId) {
        MessagesController mc = MessagesController.getInstance(account);
        if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User u = mc.getUser(dialogId);
            return u == null ? "?" : UserObject.isUserSelf(u) ? "Saved Messages" : UserObject.getUserName(u);
        }
        TLRPC.Chat c = mc.getChat(-dialogId);
        return c == null ? "?" : c.title;
    }
}

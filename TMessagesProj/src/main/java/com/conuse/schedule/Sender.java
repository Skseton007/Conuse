/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule;

import android.text.TextUtils;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.ui.ChatActivity;

/** Sends text and/or a template's file to a chat, now or as a Telegram scheduled message (UI thread). */
public final class Sender {

    private Sender() {
    }

    /** {@code scheduleDate} 0 = send now, else unix seconds (Telegram's own scheduled message). */
    public static boolean send(int account, long dialogId, String text, Templates.Template file, int scheduleDate) {
        return send(account, dialogId, text, file, scheduleDate, null, null, null);
    }

    /** Same as {@link #send(int, long, String, Templates.Template, int)} with optional reply metadata. */
    public static boolean send(int account, long dialogId, String text, Templates.Template file, int scheduleDate,
            MessageObject replyToMsg, MessageObject replyToTopMsg, ChatActivity.ReplyQuote replyQuote) {
        AccountInstance ai = AccountInstance.getInstance(account);
        org.telegram.tgnet.TLRPC.InputPeer peer = ai.getMessagesController().getInputPeer(dialogId);
        if (peer == null || peer instanceof org.telegram.tgnet.TLRPC.TL_inputPeerEmpty) {
            return false;
        }
        if (file != null && file.hasFile()) {
            String path = Templates.fileOf(file).getAbsolutePath();
            String caption = TextUtils.isEmpty(text) ? null : text;
            if (file.photo) {
                SendMessagesHelper.prepareSendingPhoto(ai, path, null, null, dialogId, replyToMsg, replyToTopMsg,
                        null, replyQuote, null, null, null, 0, null, null, true, scheduleDate, 0, false, caption,
                        null, 0, 0);
            } else {
                SendMessagesHelper.prepareSendingDocument(ai, path, path, null, caption, file.mime, dialogId,
                        replyToMsg, replyToTopMsg, null, replyQuote, null, true, scheduleDate, null, null, false);
            }
            return true;
        }
        if (TextUtils.isEmpty(text)) {
            return false;
        }
        SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(text, dialogId);
        p.replyToMsg = replyToMsg;
        p.replyToTopMsg = replyToTopMsg;
        p.replyQuote = replyQuote;
        p.scheduleDate = scheduleDate;
        SendMessagesHelper.getInstance(account).sendMessage(p);
        return true;
    }

    public static void sendTemplate(int account, long dialogId, Templates.Template t, int scheduleDate) {
        send(account, dialogId, t.text, t, scheduleDate);
    }

    public static void sendTemplate(int account, long dialogId, Templates.Template t, int scheduleDate,
            MessageObject replyToMsg, MessageObject replyToTopMsg, ChatActivity.ReplyQuote replyQuote) {
        send(account, dialogId, t.text, t, scheduleDate, replyToMsg, replyToTopMsg, replyQuote);
    }
}

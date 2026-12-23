/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.app.Activity;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Entry points called from upstream Telegram code. Each upstream hook is a single line marked
 * "// Conuse:" so upstream merges stay easy. Keep these methods cheap and exception-safe.
 */
public final class AiHooks {

    /** Messages older than this when they reach us (app was closed) get no auto-reply. */
    private static final int MAX_AGE_SECONDS = 30 * 60;
    private static final Set<String> seen = new LinkedHashSet<>();

    private AiHooks() {
    }

    /** NotificationsController.processNewMessages: new incoming messages (UI thread). */
    public static void onNewMessages(int account, ArrayList<MessageObject> messages, boolean isFcm) {
        if (messages == null || messages.isEmpty() || isFcm) {
            return;
        }
        try {
            MessagesController mc = MessagesController.getInstance(account);
            long self = UserConfig.getInstance(account).getClientUserId();
            int now = ConnectionsManager.getInstance(account).getCurrentTime();
            for (MessageObject m : new ArrayList<>(messages)) {
                if (m == null || m.messageOwner == null || m.isOut() || m.messageOwner instanceof TLRPC.TL_messageService) {
                    continue;
                }
                long dialogId = m.getDialogId();
                if (!DialogObject.isUserDialog(dialogId) || dialogId == self || UserObject.isService(dialogId) || UserObject.isReplyUser(dialogId)) {
                    continue; // groups, channels, secret chats, Saved Messages, service accounts
                }
                TLRPC.User user = mc.getUser(dialogId);
                if (user == null || user.bot || user.self || user.support || UserObject.isDeleted(user)) {
                    continue;
                }
                if (!markSeen(account + ":" + dialogId + ":" + m.getId())) {
                    continue;
                }
                NewUsers.onIncoming(account, dialogId, m.getId());
                com.conuse.crm.Welcome.onIncoming(account, dialogId, m.getId(), m.messageOwner.date * 1000L); // CRM: welcome message
                com.conuse.crm.CrmHooks.onIncoming(account, user, m); // CRM: track the person (own thread, no AI call)
                if (now - m.messageOwner.date > MAX_AGE_SECONDS) {
                    continue;
                }
                AiEngine.Kind kind;
                if (m.isVoice() || m.isRoundVideo()) {
                    kind = AiEngine.Kind.VOICE;
                } else if (m.messageOwner.media != null && !(m.messageOwner.media instanceof TLRPC.TL_messageMediaEmpty)
                        && !(m.messageOwner.media instanceof TLRPC.TL_messageMediaWebPage)) {
                    kind = AiEngine.Kind.MEDIA;
                } else {
                    kind = AiEngine.Kind.TEXT;
                }
                AiEngine.onIncoming(account, dialogId, new AiEngine.Incoming(m.getId(), m.messageOwner.message, kind));
            }
        } catch (Throwable ignore) {
            // never break Telegram's notification path
        }
    }

    /** MessagesController.updateInterfaceWithMessages: spots messages the owner sent himself (UI thread). */
    public static void onDialogMessages(int account, long dialogId, ArrayList<MessageObject> messages, int mode) {
        if (mode != 0 || messages == null || dialogId <= 0 || !DialogObject.isUserDialog(dialogId)) {
            return;
        }
        try {
            if (dialogId == UserConfig.getInstance(account).getClientUserId()) {
                return;
            }
            for (MessageObject m : messages) {
                if (m != null && m.isOut() && !(m.messageOwner instanceof TLRPC.TL_messageService)) {
                    com.conuse.crm.CrmHooks.onOutgoing(account, dialogId, m); // CRM: owner/AI/CRM wrote
                } else if (m != null && !(m.messageOwner instanceof TLRPC.TL_messageService)) {
                    // also what was already read on another device: that never reaches onNewMessages
                    com.conuse.crm.Welcome.onIncoming(account, dialogId, m.getId(), m.messageOwner.date * 1000L);
                }
            }
            for (MessageObject m : messages) {
                if (m != null && m.isOut() && !(m.messageOwner instanceof TLRPC.TL_messageService)) {
                    if (!TelegramBridge.isEngineSend(account, dialogId)) {
                        AiEngine.onOwnerMessage(account, dialogId);
                    }
                    return;
                }
            }
        } catch (Throwable ignore) {
        }
    }

    /** ChatActivity.onFragmentCreate: the owner opened a private chat. */
    public static void onChatOpened(int account, long userId) {
        try {
            if (userId > 0) {
                NeedsYou.clear(account, userId);
            }
        } catch (Throwable ignore) {
        }
    }

    /** LaunchActivity.onCreate: app is in the foreground, safe to start the foreground service. */
    public static void onAppForeground(Activity activity) {
        try {
            com.conuse.push.KeepAlive.refresh(activity); // auto-reply and/or background connection
        } catch (Throwable ignore) {
        }
        try {
            com.conuse.look.AppStyle.applyDefaultOnce(); // CRM style is the default look (once; Classic in Theme)
        } catch (Throwable ignore) {
        }
        try {
            if (com.conuse.crm.CrmPrefs.enabled()) {
                com.conuse.crm.CrmSender.reschedule(); // alarms are lost after a force stop
            }
        } catch (Throwable ignore) {
        }
    }

    /** MessagesController.dialogComparator: flagged chats go to the top. */
    public static int compareDialogs(int account, long dialog1, long dialog2) {
        try {
            return NeedsYou.compare(account, dialog1, dialog2);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** DialogCell.buildLayout: prefixes the preview line with "Needs you" / "New user". */
    public static CharSequence decoratePreview(int account, long dialogId, CharSequence preview) {
        if (dialogId <= 0) {
            return preview;
        }
        try {
            NeedsYou.Flag flag = NeedsYou.get(account, dialogId);
            String label;
            int color;
            if (flag != null) {
                label = "● Needs you · ";
                color = 0xFFE53935;
            } else if (NewUsers.hasTag(account, dialogId)) {
                label = "New user · ";
                color = 0xFF2E8BE6;
            } else {
                return preview;
            }
            SpannableStringBuilder sb = new SpannableStringBuilder(label);
            sb.setSpan(new ForegroundColorSpan(color), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (preview != null) {
                sb.append(preview);
            }
            return sb;
        } catch (Throwable t) {
            return preview;
        }
    }

    private static synchronized boolean markSeen(String id) {
        if (!seen.add(id)) {
            return false;
        }
        if (seen.size() > 2000) {
            seen.remove(seen.iterator().next());
        }
        return true;
    }
}

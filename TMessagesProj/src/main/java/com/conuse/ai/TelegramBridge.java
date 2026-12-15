/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The only place where the AI module talks to Telegram: send text, typing, copy a channel post
 * (no "Forwarded from"), read a message, check chat history, resolve post links. All callbacks
 * arrive on the UI thread.
 */
public final class TelegramBridge {

    public interface Done<T> {
        void run(T value);
    }

    public static final class PostRef {
        public long channelId;
        public int messageId;
        public String title = "";
        public String error;
    }

    /** How long after the engine sends something an outgoing message still counts as the engine's. */
    private static final long ENGINE_WINDOW_MS = 20_000;
    private static final ConcurrentHashMap<String, Long> engineWindow = new ConcurrentHashMap<>();
    private static int sendingDepth;

    private TelegramBridge() {
    }

    /** True while (or shortly after) the engine itself sends into this chat. */
    public static boolean isEngineSend(int account, long dialogId) {
        if (sendingDepth > 0) {
            return true;
        }
        Long until = engineWindow.get(account + ":" + dialogId);
        return until != null && until > SystemClock.elapsedRealtime();
    }

    /** Another Conuse module (CRM) sends into this chat: the engine must not treat it as the owner taking over. */
    public static void markExternalSend(int account, long dialogId) {
        markEngineSend(account, dialogId);
    }

    private static void markEngineSend(int account, long dialogId) {
        engineWindow.put(account + ":" + dialogId, SystemClock.elapsedRealtime() + ENGINE_WINDOW_MS);
    }

    /** UI thread. */
    public static void sendText(int account, long dialogId, String text) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        // updateInterfaceWithMessages runs inside sendMessage, so the depth counter marks it as ours
        sendingDepth++;
        try {
            SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(text, dialogId));
        } finally {
            sendingDepth--;
        }
    }

    /** UI thread. Shows "typing…" to the user for a few seconds. */
    public static void sendTyping(int account, long dialogId) {
        MessagesController.getInstance(account).sendTyping(dialogId, 0, 0, 0);
    }

    /** Sends a copy of a message (from a channel or Saved Messages) without the "Forwarded from" header. */
    public static void copyMessage(int account, long fromDialogId, int messageId, long toDialogId, Done<String> done) {
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.TL_messages_forwardMessages req = new TLRPC.TL_messages_forwardMessages();
        req.from_peer = mc.getInputPeer(fromDialogId);
        req.to_peer = mc.getInputPeer(toDialogId);
        if (req.from_peer == null || req.to_peer == null || req.from_peer instanceof TLRPC.TL_inputPeerEmpty) {
            done.run("Channel not available in this account");
            return;
        }
        req.id.add(messageId);
        req.random_id.add(Utilities.random.nextLong());
        req.drop_author = true;
        markEngineSend(account, toDialogId);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response instanceof TLRPC.Updates) {
                mc.processUpdates((TLRPC.Updates) response, false);
            }
            AndroidUtilities.runOnUIThread(() -> {
                markEngineSend(account, toDialogId);
                done.run(error == null ? null : error.text);
            });
        });
    }

    /** Reads one message; messageId 0 = the pinned message of that chat. Result null on failure. */
    public static void fetchMessage(int account, long peerDialogId, int messageId, Done<TLRPC.Message> done) {
        MessagesController mc = MessagesController.getInstance(account);
        TLObject req;
        if (messageId == 0) {
            TLRPC.TL_messages_search search = new TLRPC.TL_messages_search();
            search.peer = mc.getInputPeer(peerDialogId);
            search.q = "";
            search.filter = new TLRPC.TL_inputMessagesFilterPinned();
            search.limit = 1;
            req = search;
        } else if (peerDialogId < 0) {
            TLRPC.TL_channels_getMessages get = new TLRPC.TL_channels_getMessages();
            get.channel = mc.getInputChannel(-peerDialogId);
            get.id.add(messageId);
            req = get;
        } else {
            TLRPC.TL_messages_getMessages get = new TLRPC.TL_messages_getMessages();
            get.id.add(messageId);
            req = get;
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            TLRPC.Message found = null;
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                mc.putUsers(res.users, false);
                mc.putChats(res.chats, false);
                for (TLRPC.Message m : res.messages) {
                    if (m instanceof TLRPC.TL_messageEmpty) {
                        continue;
                    }
                    if (messageId == 0 || m.id == messageId) {
                        found = m;
                        break;
                    }
                }
            }
            done.run(found);
        }));
    }

    /** Whether the chat has any message older than messageId. Null when the request failed. */
    public static void hasMessagesBefore(int account, long userId, int messageId, Done<Boolean> done) {
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = mc.getInputPeer(userId);
        req.offset_id = messageId;
        req.limit = 10; // skip service notices such as "X joined Telegram"
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.messages_Messages) {
                boolean older = false;
                for (TLRPC.Message m : ((TLRPC.messages_Messages) response).messages) {
                    if (m.id < messageId && !(m instanceof TLRPC.TL_messageEmpty) && !(m instanceof TLRPC.TL_messageService)) {
                        older = true;
                    }
                }
                done.run(older);
            } else {
                done.run(null);
            }
        }));
    }

    /** Parses t.me/name/123 or t.me/c/123456/78 and finds the channel. */
    public static void resolvePostLink(int account, String link, Done<PostRef> done) {
        PostRef ref = new PostRef();
        String s = link == null ? "" : link.trim();
        if (!s.startsWith("http")) {
            s = "https://" + s.replaceFirst("^@", "t.me/");
        }
        Uri uri;
        try {
            uri = Uri.parse(s);
        } catch (Exception e) {
            uri = null;
        }
        String host = uri == null ? null : uri.getHost();
        if (uri == null || host == null || !(host.endsWith("t.me") || host.endsWith("telegram.me"))) {
            ref.error = "Use a post link like https://t.me/channel/123";
            done.run(ref);
            return;
        }
        java.util.List<String> parts = uri.getPathSegments();
        MessagesController mc = MessagesController.getInstance(account);
        try {
            if (parts.size() >= 3 && "c".equals(parts.get(0))) {
                ref.channelId = Long.parseLong(parts.get(1));
                ref.messageId = Integer.parseInt(parts.get(2));
                TLRPC.Chat chat = mc.getChat(ref.channelId);
                if (chat == null) {
                    ref.error = "Open or join that channel in this account first";
                } else {
                    ref.title = chat.title;
                }
                done.run(ref);
                return;
            }
            if (parts.size() >= 2) {
                String username = parts.get(0);
                ref.messageId = Integer.parseInt(parts.get(1));
                TLObject cached = mc.getUserOrChat(username);
                if (cached instanceof TLRPC.Chat) {
                    ref.channelId = ((TLRPC.Chat) cached).id;
                    ref.title = ((TLRPC.Chat) cached).title;
                    done.run(ref);
                    return;
                }
                TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
                req.username = username;
                ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                    if (response instanceof TLRPC.TL_contacts_resolvedPeer) {
                        TLRPC.TL_contacts_resolvedPeer res = (TLRPC.TL_contacts_resolvedPeer) response;
                        mc.putUsers(res.users, false);
                        mc.putChats(res.chats, false);
                        for (TLRPC.Chat c : res.chats) {
                            if (res.peer != null && c.id == res.peer.channel_id) {
                                ref.channelId = c.id;
                                ref.title = c.title;
                            }
                        }
                    }
                    if (ref.channelId == 0) {
                        ref.error = error != null ? error.text : "Channel not found";
                    }
                    done.run(ref);
                }));
                return;
            }
        } catch (NumberFormatException ignore) {
        }
        ref.error = "Use a post link like https://t.me/channel/123";
        done.run(ref);
    }

    public static long selfId(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }
}

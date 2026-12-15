/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Channels and groups where this account is the owner or an admin (the only chats the tools touch). */
public final class AdminChats {

    public static final class Entry {
        public long chatId;
        public TLRPC.Chat chat;
        public String title;
        /** Broadcast channel (not a group). */
        public boolean channel;
        public boolean creator;

        public long dialogId() {
            return -chatId;
        }

        /** Channel: owner or "edit messages" right. Groups: only your own messages can be edited. */
        public boolean canEditAllPosts() {
            return channel && (creator || (chat.admin_rights != null && chat.admin_rights.edit_messages));
        }

        public boolean canChangeInfo() {
            return ChatObject.canChangeChatInfo(chat);
        }

        public boolean canPost() {
            return channel ? ChatObject.canPost(chat) : ChatObject.canWriteToChat(chat);
        }

        public String kindLabel() {
            String kind = channel ? "Channel" : "Group";
            String role = creator ? "owner" : "admin";
            String vis = ChatObject.isPublic(chat) ? "public" : "private";
            return kind + " · " + vis + " · " + role;
        }
    }

    private AdminChats() {
    }

    public static boolean isAdmin(TLRPC.Chat chat) {
        if (chat == null || ChatObject.isNotInChat(chat) || chat.migrated_to != null || chat.deactivated) {
            return false;
        }
        return chat.creator || chat.admin_rights != null;
    }

    /** From the chats loaded so far (main list + archive). */
    public static List<Entry> list(int account) {
        MessagesController mc = MessagesController.getInstance(account);
        List<Entry> out = new ArrayList<>();
        HashSet<Long> seen = new HashSet<>();
        List<TLRPC.Dialog> dialogs = new ArrayList<>(mc.getAllDialogs());
        dialogs.addAll(mc.getDialogs(1));
        for (TLRPC.Dialog d : dialogs) {
            if (!DialogObject.isChatDialog(d.id) || DialogObject.isFolderDialogId(d.id)) {
                continue;
            }
            long chatId = -d.id;
            if (!seen.add(chatId)) {
                continue;
            }
            TLRPC.Chat chat = mc.getChat(chatId);
            if (!isAdmin(chat)) {
                continue;
            }
            Entry e = new Entry();
            e.chatId = chatId;
            e.chat = chat;
            e.title = chat.title == null ? "?" : chat.title;
            e.channel = ChatObject.isChannelAndNotMegaGroup(chat);
            e.creator = chat.creator;
            out.add(e);
        }
        return out;
    }

    public static Entry find(int account, long chatId) {
        for (Entry e : list(account)) {
            if (e.chatId == chatId) {
                return e;
            }
        }
        return null;
    }

    /** Loads the rest of the chat list from Telegram (slowly, at most ~40 pages), then calls done. */
    public static void loadAll(int account, Runnable done) {
        loadStep(account, done, 0);
    }

    private static void loadStep(int account, Runnable done, int round) {
        MessagesController mc = MessagesController.getInstance(account);
        boolean mainDone = mc.isDialogsEndReached(0) && mc.isServerDialogsEndReached(0);
        boolean archiveDone = mc.isDialogsEndReached(1) && mc.isServerDialogsEndReached(1);
        if ((mainDone && archiveDone) || round >= 40) {
            done.run();
            return;
        }
        if (!mc.isLoadingDialogs(0) && !mainDone) {
            mc.loadDialogs(0, -1, 100, !mc.isDialogsEndReached(0));
        } else if (!mc.isLoadingDialogs(1) && !archiveDone) {
            mc.loadDialogs(1, -1, 100, !mc.isDialogsEndReached(1));
        }
        AndroidUtilities.runOnUIThread(() -> loadStep(account, done, round + 1), 1200);
    }
}

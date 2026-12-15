/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import com.conuse.channels.core.Pacer;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;

/** Telegram requests for the channel tools. Callbacks run on the UI thread. */
public final class Tg {

    public interface Reply {
        /** {@code error} null = success. */
        void run(TLObject response, TLRPC.TL_error error);
    }

    public interface Progress {
        void onPage(int scanned);
    }

    public interface Pages {
        /** Called for every page of messages; return false to stop paging. */
        boolean onPage(List<TLRPC.Message> messages);
    }

    private Tg() {
    }

    /** One request; the response's users/chats are stored, Updates are applied. */
    public static void send(int account, TLObject req, Reply reply) {
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            MessagesController mc = MessagesController.getInstance(account);
            if (response instanceof TLRPC.Updates) {
                mc.processUpdates((TLRPC.Updates) response, false);
            } else if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages m = (TLRPC.messages_Messages) response;
                AndroidUtilities.runOnUIThread(() -> {
                    mc.putUsers(m.users, false);
                    mc.putChats(m.chats, false);
                });
            }
            AndroidUtilities.runOnUIThread(() -> reply.run(response, error));
        });
    }

    /** A read request that sits out short flood waits by itself (up to 3 tries). */
    public static void read(int account, TLObject req, Reply reply) {
        read(account, req, reply, 0);
    }

    private static void read(int account, TLObject req, Reply reply, int attempt) {
        send(account, req, (response, error) -> {
            if (error != null && attempt < 3) {
                int wait = Pacer.floodSeconds(error.text);
                if (wait >= 0 && wait <= 120) {
                    AndroidUtilities.runOnUIThread(() -> read(account, req, reply, attempt + 1), wait * 1000L + 1500);
                    return;
                }
                if (Pacer.classify(error.code, error.text) == Pacer.Kind.NETWORK) {
                    AndroidUtilities.runOnUIThread(() -> read(account, req, reply, attempt + 1), 4000);
                    return;
                }
            }
            reply.run(response, error);
        });
    }

    /**
     * Pages through a chat's history, newest first, 100 per request, with a small gap.
     * {@code minId} > 0 stops at that message. {@code done} gets null or an error text.
     */
    public static void history(int account, long dialogId, int minId, Pages pages, Done done) {
        historyPage(account, dialogId, 0, minId, pages, done);
    }

    public interface Done {
        void run(String error);
    }

    private static void historyPage(int account, long dialogId, int offsetId, int minId, Pages pages, Done done) {
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = mc.getInputPeer(dialogId);
        if (req.peer == null || req.peer instanceof TLRPC.TL_inputPeerEmpty) {
            done.run("CHANNEL_PRIVATE");
            return;
        }
        req.offset_id = offsetId;
        req.limit = 100;
        req.min_id = Math.max(0, minId);
        read(account, req, (response, error) -> {
            if (error != null) {
                done.run(error.text);
                return;
            }
            if (!(response instanceof TLRPC.messages_Messages)) {
                done.run(null);
                return;
            }
            ArrayList<TLRPC.Message> msgs = ((TLRPC.messages_Messages) response).messages;
            if (msgs.isEmpty()) {
                done.run(null);
                return;
            }
            int lowest = Integer.MAX_VALUE;
            for (TLRPC.Message m : msgs) {
                lowest = Math.min(lowest, m.id);
            }
            if (!pages.onPage(msgs) || lowest <= 1 || (minId > 0 && lowest <= minId + 1)) {
                done.run(null);
                return;
            }
            final int next = lowest;
            AndroidUtilities.runOnUIThread(() -> historyPage(account, dialogId, next, minId, pages, done), 450);
        });
    }
}

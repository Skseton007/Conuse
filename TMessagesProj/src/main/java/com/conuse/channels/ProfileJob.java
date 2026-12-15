/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import android.text.TextUtils;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;

/** Gives many channels and groups the same name, description and/or photo. */
public final class ProfileJob extends ChannelJob {

    public static final String KIND = "profile";
    private static final int TITLE = 0;
    private static final int ABOUT = 1;
    private static final int PHOTO = 2;

    private final long[] chatIds;
    private final String newTitle;
    private final String newAbout;
    /** Uploaded once by the screen; null after a restart (then photo steps are skipped). */
    private final TLRPC.InputFile photoFile;
    private final boolean wantsPhoto;
    /** After the first chat got the photo, the rest reuse that photo instead of the upload. */
    private TLRPC.InputPhoto reusePhoto;
    private final List<long[]> steps = new ArrayList<>();
    private final int resumeIndex;
    private int index;

    public ProfileJob(int account, long[] chatIds, String newTitle, String newAbout, TLRPC.InputFile photoFile, boolean wantsPhoto) {
        this(account, chatIds, newTitle, newAbout, photoFile, wantsPhoto, 0);
    }

    private ProfileJob(int account, long[] chatIds, String newTitle, String newAbout, TLRPC.InputFile photoFile, boolean wantsPhoto, int resumeIndex) {
        super(account);
        this.chatIds = chatIds;
        this.newTitle = newTitle == null ? "" : newTitle.trim();
        this.newAbout = newAbout;
        this.photoFile = photoFile;
        this.wantsPhoto = wantsPhoto;
        this.resumeIndex = Math.max(0, resumeIndex);
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public String title() {
        return "Name/photo/description · " + chatIds.length + (chatIds.length == 1 ? " chat" : " chats");
    }

    @Override
    public long baseGapMs() {
        return 2500;
    }

    @Override
    public void prepare(Tg.Progress progress, PrepareDone done) {
        steps.clear();
        index = 0;
        StringBuilder chats = new StringBuilder();
        StringBuilder noRight = new StringBuilder();
        int ok = 0;
        for (long id : chatIds) {
            AdminChats.Entry e = AdminChats.find(account, id);
            if (e == null) {
                continue;
            }
            if (!e.canChangeInfo()) {
                noRight.append("\n• ").append(e.title);
                continue;
            }
            ok++;
            chats.append("\n• ").append(e.title);
            if (!newTitle.isEmpty()) {
                steps.add(new long[]{id, TITLE});
            }
            if (newAbout != null) {
                steps.add(new long[]{id, ABOUT});
            }
            if (wantsPhoto) {
                steps.add(new long[]{id, PHOTO});
            }
        }
        total = steps.size();
        index = Math.min(resumeIndex, steps.size());
        this.done = index;
        if (!hasNext()) {
            done.run(null, noRight.length() > 0 ? "You don't have the \"change info\" right in the selected chats." : "Nothing left to change.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Chats that will change: ").append(ok);
        if (index > 0) {
            sb.append("\nResuming from step ").append(index + 1).append(" of ").append(total).append('.');
        }
        if (!newTitle.isEmpty()) {
            sb.append("\n\nNew name: ").append(newTitle);
        }
        if (newAbout != null) {
            sb.append("\nNew description: ").append(newAbout.isEmpty() ? "(empty)" : BulkEditJob.clip(newAbout));
        }
        if (wantsPhoto) {
            sb.append("\nNew photo: yes").append(photoFile == null ? " (pick it again — it was lost when the app closed)" : "");
        }
        sb.append("\n").append(chats);
        if (noRight.length() > 0) {
            sb.append("\n\nSkipped (no \"change info\" right):").append(noRight);
        }
        done.run(sb.toString(), null);
    }

    @Override
    public boolean hasNext() {
        return index < steps.size();
    }

    @Override
    public void step(StepOut out) {
        long[] s = steps.get(index);
        long chatId = s[0];
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.Chat chat = mc.getChat(chatId);
        if (chat == null) {
            out.same("Chat not found");
            return;
        }
        boolean channel = ChatObject.isChannel(chat);
        TLObject req;
        if (s[1] == TITLE) {
            if (TextUtils.equals(chat.title, newTitle)) {
                out.same("Already the same");
                return;
            }
            if (channel) {
                TLRPC.TL_channels_editTitle r = new TLRPC.TL_channels_editTitle();
                r.channel = mc.getInputChannel(chatId);
                r.title = newTitle;
                req = r;
            } else {
                TLRPC.TL_messages_editChatTitle r = new TLRPC.TL_messages_editChatTitle();
                r.chat_id = chatId;
                r.title = newTitle;
                req = r;
            }
        } else if (s[1] == ABOUT) {
            TLRPC.TL_messages_editChatAbout r = new TLRPC.TL_messages_editChatAbout();
            r.peer = mc.getInputPeer(-chatId);
            r.about = newAbout;
            req = r;
        } else {
            TLRPC.InputChatPhoto photo;
            if (reusePhoto != null) {
                TLRPC.TL_inputChatPhoto p = new TLRPC.TL_inputChatPhoto();
                p.id = reusePhoto;
                photo = p;
            } else if (photoFile != null) {
                TLRPC.TL_inputChatUploadedPhoto p = new TLRPC.TL_inputChatUploadedPhoto();
                p.file = photoFile;
                p.flags |= 1;
                photo = p;
            } else {
                out.same("Photo needs to be picked again");
                return;
            }
            if (channel) {
                TLRPC.TL_channels_editPhoto r = new TLRPC.TL_channels_editPhoto();
                r.channel = mc.getInputChannel(chatId);
                r.photo = photo;
                req = r;
            } else {
                TLRPC.TL_messages_editChatPhoto r = new TLRPC.TL_messages_editChatPhoto();
                r.chat_id = chatId;
                r.photo = photo;
                req = r;
            }
        }
        final boolean isPhoto = s[1] == PHOTO;
        Tg.send(account, req, (response, error) -> {
            if (error != null) {
                out.error(error);
                return;
            }
            if (isPhoto && reusePhoto == null && response instanceof TLRPC.Updates) {
                reusePhoto = photoFrom((TLRPC.Updates) response);
            }
            out.ok();
        });
    }

    private static TLRPC.InputPhoto photoFrom(TLRPC.Updates updates) {
        List<TLRPC.Update> list = new ArrayList<>(updates.updates);
        if (updates.update != null) {
            list.add(updates.update);
        }
        for (TLRPC.Update u : list) {
            TLRPC.Message m = null;
            if (u instanceof org.telegram.tgnet.tl.TL_update.TL_updateNewChannelMessage) {
                m = ((org.telegram.tgnet.tl.TL_update.TL_updateNewChannelMessage) u).message;
            } else if (u instanceof org.telegram.tgnet.tl.TL_update.TL_updateNewMessage) {
                m = ((org.telegram.tgnet.tl.TL_update.TL_updateNewMessage) u).message;
            }
            if (m != null && m.action instanceof TLRPC.TL_messageActionChatEditPhoto && m.action.photo != null) {
                TLRPC.Photo p = m.action.photo;
                TLRPC.TL_inputPhoto in = new TLRPC.TL_inputPhoto();
                in.id = p.id;
                in.access_hash = p.access_hash;
                in.file_reference = p.file_reference == null ? new byte[0] : p.file_reference;
                return in;
            }
        }
        return null;
    }

    @Override
    public int advance(boolean fatal) {
        long chat = steps.get(index)[0];
        index++;
        if (!fatal) {
            return 0;
        }
        int skipped = 0;
        while (index < steps.size() && steps.get(index)[0] == chat) {
            index++;
            skipped++;
        }
        return skipped;
    }

    @Override
    protected void writeSpec(JSONObject o) throws JSONException {
        o.put("chats", array(chatIds));
        o.put("title", newTitle);
        if (newAbout != null) {
            o.put("about", newAbout);
        }
        o.put("photo", wantsPhoto);
        o.put("index", index);
    }

    static ProfileJob read(int account, JSONObject o) {
        return new ProfileJob(account, longs(o.optJSONArray("chats")), o.optString("title"),
                o.has("about") ? o.optString("about") : null, null, o.optBoolean("photo"), o.optInt("index"));
    }
}

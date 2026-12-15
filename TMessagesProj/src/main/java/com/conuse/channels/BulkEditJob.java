/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import com.conuse.channels.core.TextEdit;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bulk edit posts: find and replace a word or @username and/or add a footer line, across the
 * selected channels and groups. Channels: every post (owner or "edit messages" right). Groups: only
 * your own messages. Re-running is safe: edited posts no longer match, a footer is added once.
 */
public final class BulkEditJob extends ChannelJob {

    public static final String KIND = "bulk_edit";

    static final class Item {
        long dialogId;
        int msgId;
        String text;
        ArrayList<TLRPC.MessageEntity> entities;
        boolean noWebpage;
        boolean invertMedia;
    }

    private final long[] chatIds;
    private final TextEdit.Options options;
    private final List<Item> items = new ArrayList<>();
    private int index;

    public BulkEditJob(int account, long[] chatIds, TextEdit.Options options) {
        super(account);
        this.chatIds = chatIds;
        this.options = options;
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public String title() {
        return "Bulk edit · " + chatIds.length + (chatIds.length == 1 ? " chat" : " chats");
    }

    @Override
    public long baseGapMs() {
        return 1500;
    }

    @Override
    public void prepare(Tg.Progress progress, PrepareDone done) {
        items.clear();
        index = 0;
        LinkedHashMap<String, Integer> skipped = new LinkedHashMap<>();
        List<String[]> samples = new ArrayList<>();
        int[] scanned = {0};
        scanChat(0, skipped, samples, scanned, progress, done);
    }

    private void scanChat(int i, LinkedHashMap<String, Integer> skipped, List<String[]> samples, int[] scanned,
                          Tg.Progress progress, PrepareDone done) {
        if (i >= chatIds.length) {
            total = items.size();
            done.run(preview(skipped, samples, scanned[0]), null);
            return;
        }
        AdminChats.Entry chat = AdminChats.find(account, chatIds[i]);
        if (chat == null) {
            add(skipped, "Chat not found or you are no longer an admin", 1);
            scanChat(i + 1, skipped, samples, scanned, progress, done);
            return;
        }
        MessagesController mc = MessagesController.getInstance(account);
        int captionLimit = mc.getCaptionMaxLengthLimit();
        int textLimit = mc.maxMessageLength > 0 ? mc.maxMessageLength : 4096;
        Tg.history(account, chat.dialogId(), 0, page -> {
            for (TLRPC.Message m : page) {
                scanned[0]++;
                String why = check(chat, m, captionLimit, textLimit, samples);
                if (why != null) {
                    add(skipped, why, 1);
                }
            }
            progress.onPage(scanned[0]);
            return true;
        }, error -> {
            if (error != null) {
                add(skipped, chat.title + ": " + com.conuse.channels.core.Pacer.explain(error), 1);
            }
            scanChat(i + 1, skipped, samples, scanned, progress, done);
        });
    }

    /** Adds the post to the work list, or returns why it is skipped (null = no change needed or added). */
    private String check(AdminChats.Entry chat, TLRPC.Message m, int captionLimit, int textLimit, List<String[]> samples) {
        if (m instanceof TLRPC.TL_messageService || m instanceof TLRPC.TL_messageEmpty) {
            return null;
        }
        boolean caption = false;
        boolean textMsg = m.media == null || m.media instanceof TLRPC.TL_messageMediaEmpty || m.media instanceof TLRPC.TL_messageMediaWebPage;
        if (m.media instanceof TLRPC.TL_messageMediaPhoto) {
            caption = true;
        } else if (m.media instanceof TLRPC.TL_messageMediaDocument) {
            TLRPC.Document doc = m.media.document;
            caption = doc != null && !MessageObject.isStickerDocument(doc) && !MessageObject.isAnimatedStickerDocument(doc, true)
                    && !MessageObject.isRoundVideoDocument(doc);
        }
        TextEdit.Options probe = options;
        List<TextEdit.Span> spans = new ArrayList<>();
        if (m.entities != null) {
            for (TLRPC.MessageEntity e : m.entities) {
                spans.add(new TextEdit.Span(e.offset, e.length, e));
            }
        }
        TextEdit.Result r = TextEdit.apply(m.message, spans, probe);
        if (!r.changed()) {
            return null;
        }
        if (!chat.canEditAllPosts() && !m.out) {
            return chat.channel ? "You don't have the \"edit messages\" right" : "Groups: only your own messages can be edited";
        }
        if (m.fwd_from != null) {
            return "Forwarded post (Telegram doesn't allow editing it)";
        }
        if (m.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            return "Has bot buttons (skipped so the buttons stay)";
        }
        if (!caption && !textMsg) {
            return "This kind of post has no text (poll, sticker, …)";
        }
        if (TextEdit.tooLong(r.text, caption ? captionLimit : textLimit)) {
            return "Would be longer than Telegram allows";
        }
        Item it = new Item();
        it.dialogId = chat.dialogId();
        it.msgId = m.id;
        it.text = r.text;
        it.entities = new ArrayList<>();
        for (TextEdit.Span s : r.spans) {
            TLRPC.MessageEntity e = (TLRPC.MessageEntity) s.tag;
            e.offset = s.offset;
            e.length = s.length;
            it.entities.add(e);
        }
        it.noWebpage = textMsg && !(m.media instanceof TLRPC.TL_messageMediaWebPage);
        it.invertMedia = m.invert_media;
        items.add(it);
        if (samples.size() < 2) {
            samples.add(new String[]{chat.title, m.message == null ? "" : m.message, r.text});
        }
        return null;
    }

    private static void add(Map<String, Integer> map, String key, int n) {
        map.put(key, (map.containsKey(key) ? map.get(key) : 0) + n);
    }

    private String preview(LinkedHashMap<String, Integer> skipped, List<String[]> samples, int scanned) {
        StringBuilder sb = new StringBuilder();
        sb.append("Posts checked: ").append(scanned).append('\n');
        sb.append("Posts that will change: ").append(items.size()).append('\n');
        int skippedTotal = 0;
        for (int n : skipped.values()) {
            skippedTotal += n;
        }
        sb.append("Skipped: ").append(skippedTotal);
        for (Map.Entry<String, Integer> e : skipped.entrySet()) {
            sb.append("\n• ").append(e.getKey()).append(" — ").append(e.getValue());
        }
        for (String[] s : samples) {
            sb.append("\n\n").append(s[0]).append("\nBEFORE:\n").append(clip(s[1])).append("\nAFTER:\n").append(clip(s[2]));
        }
        long minutes = Math.max(1, items.size() * (baseGapMs() + 700) / 60_000);
        if (!items.isEmpty()) {
            sb.append("\n\nTakes about ").append(minutes).append(" min at a safe pace.");
        }
        return sb.toString();
    }

    static String clip(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    @Override
    public boolean hasNext() {
        return index < items.size();
    }

    @Override
    public void step(StepOut out) {
        Item it = items.get(index);
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.TL_messages_editMessage req = new TLRPC.TL_messages_editMessage();
        req.peer = mc.getInputPeer(it.dialogId);
        req.id = it.msgId;
        req.message = it.text;
        req.flags |= 2048;
        if (!it.entities.isEmpty()) {
            req.entities = it.entities;
            req.flags |= 8;
        }
        req.no_webpage = it.noWebpage;
        req.invert_media = it.invertMedia;
        Tg.send(account, req, (response, error) -> {
            if (error == null) {
                out.ok();
            } else {
                out.error(error);
            }
        });
    }

    @Override
    public int advance(boolean fatal) {
        long dialog = items.get(index).dialogId;
        index++;
        if (!fatal) {
            return 0;
        }
        int skipped = 0;
        while (index < items.size() && items.get(index).dialogId == dialog) {
            index++;
            skipped++;
        }
        return skipped;
    }

    @Override
    protected void writeSpec(JSONObject o) throws JSONException {
        o.put("chats", array(chatIds));
        o.put("find", options.find);
        o.put("replace", options.replace);
        o.put("matchCase", options.matchCase);
        o.put("wholeWord", options.wholeWord);
        o.put("footer", options.footer);
    }

    static BulkEditJob read(int account, JSONObject o) {
        TextEdit.Options opt = new TextEdit.Options();
        opt.find = o.optString("find");
        opt.replace = o.optString("replace");
        opt.matchCase = o.optBoolean("matchCase");
        opt.wholeWord = o.optBoolean("wholeWord", true);
        opt.footer = o.optString("footer");
        return new BulkEditJob(account, longs(o.optJSONArray("chats")), opt);
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import com.conuse.channels.core.MessageBatcher;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Copies whole posts (files, captions, albums) from one of your channels/groups to another, oldest
 * first, without the "Forwarded from" header. Remembers the last copied post, so a resumed job never
 * copies a post twice.
 */
public final class CopyPostsJob extends ChannelJob {

    public static final String KIND = "copy_posts";
    public static final int MODE_ALL = 0;
    public static final int MODE_LAST = 1;
    public static final int MODE_FROM_ID = 2;
    private static final int BATCH = 10;

    private final long sourceChatId;
    private final long targetChatId;
    private final int mode;
    private final int value;
    /** Highest source message id already copied. */
    private int cursor;
    private long seed = Utilities.random.nextLong();

    /** One fixed, well spread number per job and post. */
    static long randomId(long seed, int id) {
        long x = seed + id * 0x9E3779B97F4A7C15L;
        x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
        x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
        x ^= x >>> 31;
        return x == 0 ? 1 : x;
    }
    private List<List<Integer>> batches = new ArrayList<>();
    private int index;

    public CopyPostsJob(int account, long sourceChatId, long targetChatId, int mode, int value, int cursor) {
        super(account);
        this.sourceChatId = sourceChatId;
        this.targetChatId = targetChatId;
        this.mode = mode;
        this.value = value;
        this.cursor = cursor;
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public String title() {
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.Chat s = mc.getChat(sourceChatId);
        TLRPC.Chat t = mc.getChat(targetChatId);
        return "Copy posts · " + (s == null ? "?" : s.title) + " → " + (t == null ? "?" : t.title);
    }

    @Override
    public long baseGapMs() {
        return 3000;
    }

    @Override
    public void prepare(Tg.Progress progress, PrepareDone done) {
        index = 0;
        AdminChats.Entry src = AdminChats.find(account, sourceChatId);
        AdminChats.Entry dst = AdminChats.find(account, targetChatId);
        if (src == null || dst == null) {
            done.run(null, "Both chats must be channels or groups where you are the owner or an admin.");
            return;
        }
        if (sourceChatId == targetChatId) {
            done.run(null, "Source and target are the same chat.");
            return;
        }
        if (src.chat.noforwards) {
            done.run(null, "\"" + src.title + "\" has \"Restrict saving content\" turned on, so Telegram blocks copying from it. "
                    + "Turn it off in that chat's settings (Chat type → Content protection) and try again.");
            return;
        }
        if (!dst.canPost()) {
            done.run(null, "You can't post in \"" + dst.title + "\".");
            return;
        }
        int minId = cursor;
        if (mode == MODE_FROM_ID && value > 1) {
            minId = Math.max(minId, value - 1);
        }
        List<MessageBatcher.Post> posts = new ArrayList<>();
        int[] scanned = {0};
        Tg.history(account, src.dialogId(), minId, page -> {
            for (TLRPC.Message m : page) {
                scanned[0]++;
                if (m instanceof TLRPC.TL_messageService || m instanceof TLRPC.TL_messageEmpty) {
                    continue;
                }
                posts.add(new MessageBatcher.Post(m.id, m.grouped_id));
            }
            progress.onPage(scanned[0]);
            return mode != MODE_LAST || posts.size() < value + 10;
        }, error -> {
            if (error != null && posts.isEmpty()) {
                done.run(null, com.conuse.channels.core.Pacer.explain(error));
                return;
            }
            List<MessageBatcher.Post> chosen = posts;
            if (mode == MODE_LAST && posts.size() > value) {
                Collections.sort(posts);
                chosen = new ArrayList<>(posts.subList(posts.size() - value, posts.size()));
            }
            batches = MessageBatcher.batches(chosen, BATCH);
            total = chosen.size();
            int albums = MessageBatcher.albums(chosen);
            StringBuilder sb = new StringBuilder();
            sb.append("From: ").append(src.title).append("\nTo: ").append(dst.title);
            sb.append("\n\nPosts to copy: ").append(chosen.size());
            if (albums > 0) {
                sb.append(" (").append(albums).append(albums == 1 ? " album)" : " albums)");
            }
            if (cursor > 0) {
                sb.append("\nContinuing after post #").append(cursor).append(" (already copied before).");
            }
            sb.append("\n\nWhole posts with files and captions, oldest first, without \"Forwarded from\".");
            long minutes = Math.max(1, batches.size() * (baseGapMs() + 1500) / 60_000);
            if (!chosen.isEmpty()) {
                sb.append("\nTakes about ").append(minutes).append(" min at a safe pace.");
            }
            done.run(sb.toString(), null);
        });
    }

    @Override
    public boolean hasNext() {
        return index < batches.size();
    }

    @Override
    public int weight() {
        return index < batches.size() ? batches.get(index).size() : 1;
    }

    @Override
    public void step(StepOut out) {
        List<Integer> batch = batches.get(index);
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.TL_messages_forwardMessages req = new TLRPC.TL_messages_forwardMessages();
        req.from_peer = mc.getInputPeer(-sourceChatId);
        req.to_peer = mc.getInputPeer(-targetChatId);
        req.drop_author = true;
        for (int id : batch) {
            req.id.add(id);
            // the same number on every try: after a dropped connection Telegram knows the post was already copied
            req.random_id.add(randomId(seed, id));
        }
        Tg.send(account, req, (response, error) -> {
            if (error == null || error.text != null && error.text.contains("RANDOM_ID_DUPLICATE")) {
                out.ok();
            } else {
                out.error(error);
            }
        });
    }

    @Override
    public int advance(boolean fatal) {
        List<Integer> batch = batches.get(index);
        for (int id : batch) {
            cursor = Math.max(cursor, id);
        }
        index++;
        if (!fatal) {
            return 0;
        }
        int skipped = 0;
        while (index < batches.size()) {
            skipped += batches.get(index).size();
            index++;
        }
        return skipped;
    }

    @Override
    protected void writeSpec(JSONObject o) throws JSONException {
        o.put("source", sourceChatId);
        o.put("target", targetChatId);
        o.put("mode", mode);
        o.put("value", value);
        o.put("cursor", cursor);
        o.put("seed", String.valueOf(seed));
    }

    static CopyPostsJob read(int account, JSONObject o) {
        int mode = o.optInt("mode");
        int value = o.optInt("value");
        int cursor = o.optInt("cursor");
        // a resumed "last N" job continues from its cursor and copies whatever is newer
        CopyPostsJob job = new CopyPostsJob(account, o.optLong("source"), o.optLong("target"),
                cursor > 0 && mode == MODE_LAST ? MODE_ALL : mode, value, cursor);
        try {
            job.seed = Long.parseLong(o.optString("seed"));
        } catch (NumberFormatException ignore) {
            // saved by an older version
        }
        return job;
    }
}

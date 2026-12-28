/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import com.conuse.channels.core.ForwardPlan;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Forwards any number of chosen posts to one or more chats: oldest first, albums kept, without the
 * sender's name unless asked. One chat after the other. The whole plan and the place in it are saved,
 * so it goes on after the app was closed; the same random numbers on a repeated request keep Telegram
 * from posting anything twice.
 */
public final class ForwardJob extends ChannelJob {

    public static final String KIND = "forward";

    private final long sourceDialogId;
    private final long[] targets;
    private final int[] topics;
    private final boolean showSender;
    private final List<ForwardPlan.Step> steps;
    private final Set<Integer> needed;
    private final long seed;
    private int target;
    private int step;
    /** Source id → id of its copy in the current target (only posts a later step answers). */
    private final JSONObject links;

    public ForwardJob(int account, long sourceDialogId, long[] targets, int[] topics, boolean showSender,
                      List<ForwardPlan.Step> steps) {
        this(account, sourceDialogId, targets, topics, showSender, steps, Utilities.random.nextLong(), 0, 0, new JSONObject());
    }

    private ForwardJob(int account, long sourceDialogId, long[] targets, int[] topics, boolean showSender,
                       List<ForwardPlan.Step> steps, long seed, int target, int step, JSONObject links) {
        super(account);
        this.sourceDialogId = sourceDialogId;
        this.targets = targets;
        this.topics = topics;
        this.showSender = showSender;
        this.steps = steps;
        this.needed = ForwardPlan.neededReplies(steps);
        this.seed = seed;
        this.target = target;
        this.step = step;
        this.links = links;
        int posts = 0;
        for (ForwardPlan.Step s : steps) {
            posts += s.ids.size();
        }
        total = posts * targets.length;
    }

    @Override
    public String kind() {
        return KIND;
    }

    private String name(long dialogId) {
        MessagesController mc = MessagesController.getInstance(account);
        if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User u = mc.getUser(dialogId);
            return u == null ? "?" : (u.first_name + (u.last_name == null ? "" : " " + u.last_name)).trim();
        }
        TLRPC.Chat c = mc.getChat(-dialogId);
        return c == null ? "?" : c.title;
    }

    @Override
    public String title() {
        return "Forward · " + name(sourceDialogId) + " → "
                + (targets.length == 1 ? name(targets[0]) : targets.length + " chats");
    }

    @Override
    public long baseGapMs() {
        return 3000;
    }

    @Override
    public void prepare(Tg.Progress progress, PrepareDone done) {
        // the plan was made when the posts were chosen
        done.run("Posts to forward: " + total, null);
    }

    @Override
    public boolean hasNext() {
        return target < targets.length && step < steps.size();
    }

    @Override
    public int weight() {
        return hasNext() ? steps.get(step).ids.size() : 1;
    }

    @Override
    public void step(StepOut out) {
        ForwardPlan.Step s = steps.get(step);
        long to = targets[target];
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.TL_messages_forwardMessages req = new TLRPC.TL_messages_forwardMessages();
        req.from_peer = mc.getInputPeer(sourceDialogId);
        req.to_peer = mc.getInputPeer(to);
        req.drop_author = !showSender;
        for (int id : s.ids) {
            req.id.add(id);
            req.random_id.add(CopyPostsJob.randomId(seed + target * 0x632BE59BD9B4E019L, id));
        }
        if (topics[target] != 0) {
            req.top_msg_id = topics[target];
            req.flags |= 1 << 9;
        }
        int answered = s.replyTo == 0 ? 0 : links.optInt(String.valueOf(s.replyTo));
        if (answered != 0) {
            TLRPC.TL_inputReplyToMessage reply = new TLRPC.TL_inputReplyToMessage();
            reply.reply_to_msg_id = answered;
            if (topics[target] != 0) {
                reply.top_msg_id = topics[target];
                reply.flags |= 1;
            }
            req.reply_to = reply;
        }
        Tg.send(account, req, (response, error) -> {
            if (error == null) {
                remember(req, response);
                out.ok();
            } else if (error.text != null && error.text.contains("RANDOM_ID_DUPLICATE")) {
                out.ok();
            } else {
                out.error(error);
            }
        });
    }

    private void remember(TLRPC.TL_messages_forwardMessages req, Object response) {
        if (!(response instanceof TLRPC.Updates)) {
            return;
        }
        for (TLRPC.Update update : ((TLRPC.Updates) response).updates) {
            if (!(update instanceof org.telegram.tgnet.tl.TL_update.TL_updateMessageID)) {
                continue;
            }
            org.telegram.tgnet.tl.TL_update.TL_updateMessageID sent = (org.telegram.tgnet.tl.TL_update.TL_updateMessageID) update;
            int at = req.random_id.indexOf(sent.random_id);
            if (at >= 0 && needed.contains(req.id.get(at))) {
                try {
                    links.put(String.valueOf(req.id.get(at)), sent.id);
                } catch (JSONException ignore) {
                }
            }
        }
    }

    @Override
    public int advance(boolean fatal) {
        int skipped = 0;
        step++;
        if (fatal) {
            // the chat itself refuses (no right to post, protected posts): the rest for this chat is left
            for (; step < steps.size(); step++) {
                skipped += steps.get(step).ids.size();
            }
        }
        if (step >= steps.size()) {
            step = 0;
            target++;
            for (Iterator<String> keys = links.keys(); keys.hasNext(); ) {
                keys.next();
                keys.remove();
            }
        }
        return skipped;
    }

    @Override
    protected void writeSpec(JSONObject o) throws JSONException {
        o.put("source", sourceDialogId);
        o.put("targets", array(targets));
        JSONArray t = new JSONArray();
        for (int topic : topics) {
            t.put(topic);
        }
        o.put("topics", t);
        o.put("showSender", showSender);
        JSONArray plan = new JSONArray();
        for (ForwardPlan.Step s : steps) {
            JSONArray one = new JSONArray().put(s.replyTo);
            for (int id : s.ids) {
                one.put(id);
            }
            plan.put(one);
        }
        o.put("steps", plan);
        o.put("seed", String.valueOf(seed));
        o.put("target", target);
        o.put("step", step);
        o.put("links", links);
    }

    static ForwardJob read(int account, JSONObject o) {
        long[] targets = longs(o.optJSONArray("targets"));
        JSONArray t = o.optJSONArray("topics");
        JSONArray plan = o.optJSONArray("steps");
        if (targets.length == 0 || plan == null) {
            return null;
        }
        int[] topics = new int[targets.length];
        for (int i = 0; t != null && i < topics.length; i++) {
            topics[i] = t.optInt(i);
        }
        List<ForwardPlan.Step> steps = new ArrayList<>();
        for (int i = 0; i < plan.length(); i++) {
            JSONArray one = plan.optJSONArray(i);
            List<Integer> ids = new ArrayList<>();
            for (int k = 1; k < one.length(); k++) {
                ids.add(one.optInt(k));
            }
            steps.add(new ForwardPlan.Step(ids, one.optInt(0)));
        }
        long seed;
        try {
            seed = Long.parseLong(o.optString("seed"));
        } catch (NumberFormatException e) {
            return null;
        }
        JSONObject links = o.optJSONObject("links");
        ForwardJob job = new ForwardJob(account, o.optLong("source"), targets, topics, o.optBoolean("showSender"),
                steps, seed, o.optInt("target"), o.optInt("step"), links == null ? new JSONObject() : links);
        job.done = o.optInt("done");
        return job;
    }
}

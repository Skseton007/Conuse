/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import com.conuse.channels.core.JobReport;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.tgnet.TLRPC;

/**
 * One bulk job. Flow: {@link #prepare} scans and builds the work list (and the preview text),
 * then {@link JobRunner} calls {@link #step} / {@link #advance} item by item at a safe pace.
 * A step must not move the cursor itself: the runner advances only after success or a final
 * failure, so a flood wait or a network cut simply repeats the same step.
 */
public abstract class ChannelJob {

    public interface PrepareDone {
        /** preview text, or error (then preview is null). */
        void run(String preview, String error);
    }

    public interface StepOut {
        void ok();

        void same(String reason);

        void error(TLRPC.TL_error error);
    }

    public final int account;
    public JobReport report = new JobReport();
    public int done;
    public int total;

    protected ChannelJob(int account) {
        this.account = account;
    }

    public abstract String kind();

    public abstract String title();

    public abstract void prepare(Tg.Progress progress, PrepareDone done);

    public abstract boolean hasNext();

    public abstract void step(StepOut out);

    /** Items the current step stands for (a copy batch counts each post). */
    public int weight() {
        return 1;
    }

    /** Moves past the current step. {@code fatal}: skip what depends on it; returns how many extra items were skipped. */
    public abstract int advance(boolean fatal);

    /** Base gap between steps. */
    public abstract long baseGapMs();

    /** Spec + cursor, so the job can resume after the app was closed. */
    protected abstract void writeSpec(JSONObject o) throws JSONException;

    public final JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("kind", kind());
            o.put("account", account);
            o.put("done", done);
            o.put("total", total);
            o.put("report", report.toJson());
            writeSpec(o);
        } catch (JSONException ignore) {
        }
        return o;
    }

    public static ChannelJob fromJson(JSONObject o) {
        if (o == null) {
            return null;
        }
        int account = o.optInt("account");
        ChannelJob job;
        switch (o.optString("kind")) {
            case BulkEditJob.KIND:
                job = BulkEditJob.read(account, o);
                break;
            case ProfileJob.KIND:
                job = ProfileJob.read(account, o);
                break;
            case CopyPostsJob.KIND:
                job = CopyPostsJob.read(account, o);
                break;
            case BotJob.KIND:
                job = BotJob.read(account, o);
                break;
            case ForwardJob.KIND:
                job = ForwardJob.read(account, o);
                break;
            default:
                return null;
        }
        if (job != null) {
            job.report = JobReport.fromJson(o.optJSONObject("report"));
        }
        return job;
    }

    static long[] longs(org.json.JSONArray a) {
        if (a == null) {
            return new long[0];
        }
        long[] out = new long[a.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.optLong(i);
        }
        return out;
    }

    static org.json.JSONArray array(long[] values) {
        org.json.JSONArray a = new org.json.JSONArray();
        for (long v : values) {
            a.put(v);
        }
        return a;
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import android.content.Context;
import android.content.SharedPreferences;

import com.conuse.channels.core.JobReport;
import com.conuse.channels.core.Pacer;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.tgnet.TLRPC;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runs one channel job at a time on the UI thread at a slow, safe pace: waits out FLOOD_WAIT,
 * retries after network cuts, saves its place after every step (prefs {@code conuse_channel_jobs})
 * so an unfinished job can be resumed after the app was closed.
 */
public final class JobRunner {

    public interface Listener {
        void onJobChanged();
    }

    private static final String PREFS = "conuse_channel_jobs";
    private static final int MAX_NET_RETRIES = 8;
    private static JobRunner instance;

    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private ChannelJob job;
    private Pacer pacer;
    private boolean running;
    private boolean paused;
    private int generation;
    private int netRetries;
    /** Shown under the progress, e.g. "Telegram asked to wait 30 s". */
    private String note;

    public static JobRunner get() {
        if (instance == null) {
            instance = new JobRunner();
        }
        return instance;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public void addListener(Listener l) {
        listeners.addIfAbsent(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void changed() {
        for (Listener l : listeners) {
            l.onJobChanged();
        }
    }

    public ChannelJob current() {
        return running ? job : null;
    }

    public boolean isPaused() {
        return paused;
    }

    public String note() {
        return note;
    }

    /** A job saved by an earlier run of the app that did not finish (null if none or one is running now). */
    public JSONObject savedUnfinished() {
        if (running) {
            return null;
        }
        String s = prefs().getString("active", null);
        if (s == null) {
            return null;
        }
        try {
            return new JSONObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    public void discardSaved() {
        prefs().edit().remove("active").apply();
    }

    public JobReport lastReport() {
        String s = prefs().getString("last_report", null);
        if (s == null) {
            return null;
        }
        try {
            return JobReport.fromJson(new JSONObject(s));
        } catch (Exception e) {
            return null;
        }
    }

    public void start(ChannelJob j) {
        if (running) {
            return;
        }
        job = j;
        if (job.report.startedAt == 0) {
            job.report.startedAt = System.currentTimeMillis();
        }
        job.report.title = job.title();
        pacer = new Pacer(job.baseGapMs(), System.nanoTime());
        running = true;
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> com.conuse.push.KeepAlive.refresh(org.telegram.messenger.ApplicationLoader.applicationContext));
        paused = false;
        netRetries = 0;
        note = null;
        generation++;
        save();
        changed();
        schedule(300);
    }

    public void pause() {
        if (running && !paused) {
            paused = true;
            generation++;
            note = null;
            changed();
        }
    }

    public void resume() {
        if (running && paused) {
            paused = false;
            generation++;
            changed();
            schedule(300);
        }
    }

    public void stop() {
        if (running) {
            finish("Stopped by you");
        }
    }

    private void schedule(long delay) {
        final int gen = generation;
        AndroidUtilities.runOnUIThread(() -> {
            if (gen == generation) {
                next();
            }
        }, delay);
    }

    private void next() {
        if (!running || paused) {
            return;
        }
        if (!job.hasNext()) {
            finish(null);
            return;
        }
        final int gen = generation;
        job.step(new ChannelJob.StepOut() {
            @Override
            public void ok() {
                if (gen == generation) {
                    onOk();
                }
            }

            @Override
            public void same(String reason) {
                if (gen == generation) {
                    onSame(reason);
                }
            }

            @Override
            public void error(TLRPC.TL_error error) {
                if (gen == generation) {
                    onError(error);
                }
            }
        });
    }

    private void onOk() {
        int w = job.weight();
        for (int i = 0; i < w; i++) {
            job.report.ok();
        }
        afterStep(w, 0);
    }

    private void onSame(String reason) {
        int w = job.weight();
        for (int i = 0; i < w; i++) {
            job.report.same(reason);
        }
        afterStep(w, 0);
    }

    private void onError(TLRPC.TL_error error) {
        String text = error == null ? null : error.text;
        int code = error == null ? 0 : error.code;
        if ("MESSAGE_NOT_MODIFIED".equals(text) || "CHAT_NOT_MODIFIED".equals(text)
                || "CHAT_ABOUT_NOT_MODIFIED".equals(text) || "CHAT_TITLE_NOT_MODIFIED".equals(text)) {
            onSame(Pacer.explain(text));
            return;
        }
        switch (Pacer.classify(code, text)) {
            case FLOOD_WAIT: {
                int secs = Pacer.floodSeconds(text);
                long wait = pacer.onFloodWait(secs);
                if (wait > Pacer.MAX_AUTO_WAIT_MS) {
                    paused = true;
                    generation++;
                    note = "Telegram asked to wait " + (secs / 60) + " min. Paused — press Resume later.";
                    save();
                    changed();
                    return;
                }
                note = "Telegram asked to wait " + secs + " s — waiting, then continuing";
                changed();
                schedule(wait);
                return;
            }
            case NETWORK:
                if (++netRetries <= MAX_NET_RETRIES) {
                    note = "No connection — trying again";
                    changed();
                    schedule(Math.min(60_000, 4000L * netRetries));
                    return;
                }
                failStep(text, false);
                return;
            case FATAL:
                failStep(text, true);
                return;
            default:
                failStep(text, false);
        }
    }

    private void failStep(String error, boolean fatal) {
        String reason = Pacer.explain(error);
        int w = job.weight();
        job.report.fail(reason, w);
        int extra = job.advance(fatal);
        if (extra > 0) {
            job.report.fail(reason, extra);
        }
        job.done += w + extra;
        netRetries = 0;
        note = null;
        save();
        changed();
        schedule(pacer.nextDelay());
    }

    private void afterStep(int weight, int extra) {
        job.advance(false);
        job.done += weight + extra;
        netRetries = 0;
        note = null;
        save();
        changed();
        schedule(pacer.nextDelay());
    }

    private void save() {
        if (job != null) {
            prefs().edit().putString("active", job.toJson().toString()).apply();
        }
    }

    private void finish(String stopReason) {
        generation++;
        job.report.finishedAt = System.currentTimeMillis();
        if (stopReason != null) {
            job.report.stopped = true;
            job.report.stopReason = stopReason;
        }
        prefs().edit()
                .remove("active")
                .putString("last_report", job.report.toJson().toString())
                .apply();
        running = false;
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> com.conuse.push.KeepAlive.refresh(org.telegram.messenger.ApplicationLoader.applicationContext));
        paused = false;
        note = null;
        changed();
    }
}

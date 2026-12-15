/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.conuse.channels.ChannelJob;
import com.conuse.channels.JobRunner;
import com.conuse.channels.core.JobReport;
import com.conuse.ui.Ui;

import org.json.JSONObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LineProgressView;
import org.telegram.ui.Components.LayoutHelper;

/** Channel Tools hub: the running job (progress, pause, stop), an unfinished job to resume, the last report, and the tools. */
public class ChannelToolsActivity extends BaseFragment implements JobRunner.Listener {

    private LinearLayout jobCard;
    private boolean wasRunning;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ch_title));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];

        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_intro)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_intro_hinglish)));

        jobCard = Ui.card(context, content);

        LinearLayout tools = Ui.card(context, content);
        tools.addView(Ui.header(context, context.getString(R.string.conuse_ch_tools)));
        tools.addView(Ui.row(context, context.getString(R.string.conuse_ch_bulk_edit), R.drawable.msg_edit, true,
                () -> presentFragment(new BulkEditActivity())));
        tools.addView(Ui.row(context, context.getString(R.string.conuse_ch_profile), R.drawable.msg_photos, true,
                () -> presentFragment(new BulkProfileActivity())));
        tools.addView(Ui.row(context, context.getString(R.string.conuse_ch_copy), R.drawable.msg_copy, true,
                () -> presentFragment(new CopyPostsActivity())));
        tools.addView(Ui.row(context, context.getString(R.string.conuse_ch_bots), R.drawable.msg_bots, false,
                () -> presentFragment(new BotToolsActivity())));

        content.addView(Ui.info(context, context.getString(R.string.conuse_ch_stats_note)));

        wasRunning = JobRunner.get().current() != null;
        buildJobCard(context);
        return fragmentView;
    }

    private void buildJobCard(Context context) {
        if (jobCard == null) {
            return;
        }
        jobCard.removeAllViews();
        JobRunner runner = JobRunner.get();
        ChannelJob job = runner.current();
        jobCard.addView(Ui.header(context, context.getString(R.string.conuse_ch_job_header)));
        if (job != null) {
            jobCard.addView(Ui.body(context, job.title()));
            LineProgressView bar = new LineProgressView(context);
            bar.setProgressColor(Theme.getColor(Theme.key_featuredStickers_addButton));
            bar.setProgress(job.total == 0 ? 0 : Math.min(1f, job.done / (float) job.total), false);
            jobCard.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 3, 21, 6, 21, 6));
            String line = job.done + " / " + job.total + " · " + context.getString(R.string.conuse_ch_counts,
                    job.report.changed, job.report.unchanged, job.report.failed);
            if (runner.isPaused()) {
                line += " · " + context.getString(R.string.conuse_ch_paused);
            }
            jobCard.addView(Ui.small(context, line, Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
            if (runner.note() != null) {
                jobCard.addView(Ui.small(context, runner.note(), Theme.getColor(Theme.key_text_RedRegular)));
            }
            jobCard.addView(Ui.buttonRow(context,
                    Ui.button(context, context.getString(runner.isPaused() ? R.string.conuse_ch_resume : R.string.conuse_ch_pause), false,
                            () -> {
                                if (runner.isPaused()) {
                                    runner.resume();
                                } else {
                                    runner.pause();
                                }
                            }),
                    Ui.button(context, context.getString(R.string.conuse_ch_stop), false, runner::stop)));
            return;
        }
        JSONObject saved = runner.savedUnfinished();
        if (saved != null) {
            ChannelJob old = ChannelJob.fromJson(saved);
            String title = old == null ? "?" : old.title();
            jobCard.addView(Ui.body(context, context.getString(R.string.conuse_ch_unfinished, title)));
            jobCard.addView(Ui.buttonRow(context,
                    Ui.button(context, context.getString(R.string.conuse_ch_resume), true, () -> {
                        if (old != null) {
                            JobUi.previewAndStart(this, old, null);
                        }
                    }),
                    Ui.button(context, context.getString(R.string.conuse_ch_discard), false, () -> {
                        runner.discardSaved();
                        buildJobCard(context);
                    })));
            return;
        }
        JobReport last = runner.lastReport();
        if (last != null) {
            jobCard.addView(Ui.rowValue(context, context.getString(R.string.conuse_ch_last_report),
                    last.changed + " ✓ · " + last.failed + " ✗", R.drawable.msg_stats, false, () -> JobUi.showReport(this, last)));
        } else {
            jobCard.addView(Ui.small(context, context.getString(R.string.conuse_ch_no_job), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        }
    }

    @Override
    public void onJobChanged() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        boolean running = JobRunner.get().current() != null;
        buildJobCard(context);
        if (wasRunning && !running) {
            JobUi.showReport(this, JobRunner.get().lastReport());
        }
        wasRunning = running;
    }

    @Override
    public void onResume() {
        super.onResume();
        JobRunner.get().addListener(this);
        if (getParentActivity() != null) {
            onJobChanged();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        JobRunner.get().removeListener(this);
    }
}

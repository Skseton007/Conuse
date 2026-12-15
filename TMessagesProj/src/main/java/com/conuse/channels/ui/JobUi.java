/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.content.Context;

import com.conuse.channels.ChannelJob;
import com.conuse.channels.JobRunner;
import com.conuse.channels.core.JobReport;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

/** Preview → Start flow and the report dialog, shared by all channel tool screens. */
final class JobUi {

    private JobUi() {
    }

    static void alert(BaseFragment f, String title, String text) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(c);
        b.setTitle(title);
        b.setMessage(text);
        b.setPositiveButton(org.telegram.messenger.LocaleController.getString(R.string.OK), null);
        f.showDialog(b.create());
    }

    /** Scans, shows the preview, and starts the job on "Start". {@code onStarted} runs after start. */
    static void previewAndStart(BaseFragment f, ChannelJob job, Runnable onStarted) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        if (JobRunner.get().current() != null) {
            alert(f, c.getString(R.string.conuse_ch_busy_title), c.getString(R.string.conuse_ch_busy));
            return;
        }
        AlertDialog progress = new AlertDialog(c, AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        f.showDialog(progress);
        job.prepare(scanned -> {
        }, (preview, error) -> {
            try {
                progress.dismiss();
            } catch (Exception ignore) {
            }
            if (f.getParentActivity() == null) {
                return;
            }
            if (error != null) {
                alert(f, c.getString(R.string.conuse_ch_preview_title), error);
                return;
            }
            AlertDialog.Builder b = new AlertDialog.Builder(c);
            b.setTitle(c.getString(R.string.conuse_ch_preview_title));
            b.setMessage(preview);
            if (job.total > 0) {
                b.setPositiveButton(c.getString(R.string.conuse_ch_start), (d, w) -> {
                    JobRunner.get().start(job);
                    if (onStarted != null) {
                        onStarted.run();
                    }
                });
                b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
            } else {
                b.setPositiveButton(org.telegram.messenger.LocaleController.getString(R.string.OK), null);
            }
            f.showDialog(b.create());
        });
    }

    static void showReport(BaseFragment f, JobReport r) {
        Context c = f.getParentActivity();
        if (c == null || r == null) {
            return;
        }
        alert(f, c.getString(R.string.conuse_ch_report_title) + (r.title.isEmpty() ? "" : " · " + r.title), r.toText());
    }
}

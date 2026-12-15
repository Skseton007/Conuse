/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.conuse.browser.downloads.DownloadItem;
import com.conuse.browser.downloads.Downloads;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The browser's download manager: running, paused, failed and completed downloads. */
public class DownloadsActivity extends ScreenActivity implements Downloads.Listener {

    private static final class Views {
        TextView status;
        ProgressBar bar;
    }

    private final Map<Long, Views> rows = new HashMap<>();
    private String shown = "";

    @Override
    protected String screenTitle() {
        return "Downloads";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Downloads.addListener(this);
    }

    @Override
    protected void onDestroy() {
        Downloads.removeListener(this);
        super.onDestroy();
    }

    @Override
    public void onDownloadsChanged() {
        if (!signature().equals(shown)) {
            refresh();
            return;
        }
        for (DownloadItem d : Downloads.list()) {
            Views v = rows.get(d.id);
            if (v != null) update(d, v);
        }
    }

    private static String signature() {
        StringBuilder sb = new StringBuilder();
        for (DownloadItem d : Downloads.list()) {
            sb.append(d.id).append(':').append(d.state).append(';');
        }
        return sb.toString();
    }

    @Override
    protected void build() {
        rows.clear();
        shown = signature();
        List<DownloadItem> all = Downloads.list();
        group("Running", all, DownloadItem.RUNNING, DownloadItem.QUEUED);
        group("Paused", all, DownloadItem.PAUSED);
        group("Failed", all, DownloadItem.FAILED);
        group("Completed", all, DownloadItem.DONE);
        if (all.isEmpty()) {
            info(section(null), "Nothing downloaded yet. Files you download in the browser appear here and are saved in a \"Conuse\" folder.");
        }
    }

    private void group(String title, List<DownloadItem> all, int... states) {
        LinearLayout box = null;
        for (DownloadItem d : all) {
            for (int s : states) {
                if (d.state != s) continue;
                if (box == null) box = section(title);
                add(box, d);
            }
        }
    }

    private void add(LinearLayout box, DownloadItem d) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(21), dp(10), dp(12), dp(4));

        TextView name = new TextView(this);
        name.setText(d.name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        name.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name);

        Views v = new Views();
        v.status = new TextView(this);
        v.status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        v.status.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        row.addView(v.status);
        v.bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        v.bar.setMax(1000);
        v.bar.setVisibility(d.state == DownloadItem.DONE ? View.GONE : View.VISIBLE);
        row.addView(v.bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8, 0, 4, 9, 0));

        LinearLayout buttons = new LinearLayout(this);
        long id = d.id;
        if (d.state == DownloadItem.RUNNING || d.state == DownloadItem.QUEUED) {
            button(buttons, "Pause", () -> Downloads.pause(id));
            button(buttons, "Cancel", () -> Downloads.remove(id, false));
        } else if (d.state == DownloadItem.PAUSED) {
            button(buttons, "Resume", () -> Downloads.resume(id));
            button(buttons, "Cancel", () -> Downloads.remove(id, false));
        } else if (d.state == DownloadItem.FAILED) {
            button(buttons, "Retry", () -> Downloads.resume(id));
            button(buttons, "Remove", () -> Downloads.remove(id, false));
        } else {
            button(buttons, d.name.toLowerCase().endsWith(".apk") ? "Install" : "Open", () -> DownloadUi.open(this, d));
            button(buttons, "Share", () -> DownloadUi.share(this, d));
            button(buttons, "Delete", () -> delete(d));
            row.setOnClickListener(x -> DownloadUi.open(this, d));
        }
        row.addView(buttons);
        box.addView(row);
        rows.put(d.id, v);
        update(d, v);
    }

    private void delete(DownloadItem d) {
        new AlertDialog.Builder(this)
                .setTitle("Delete")
                .setMessage(d.name)
                .setPositiveButton("Delete file", (x, w) -> Downloads.remove(d.id, true))
                .setNeutralButton("Only from list", (x, w) -> Downloads.remove(d.id, false))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void button(LinearLayout row, String text, Runnable click) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTypeface(AndroidUtilities.bold());
        t.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        t.setPadding(0, dp(8), dp(24), dp(8));
        t.setOnClickListener(x -> click.run());
        row.addView(t);
    }

    private void update(DownloadItem d, Views v) {
        long got = d.received();
        long total = d.total();
        String status;
        if (d.state == DownloadItem.DONE) {
            status = size(d.size) + " · " + DateUtils.getRelativeTimeSpanString(d.time);
        } else {
            status = total > 0 ? size(got) + " of " + size(total) : size(got);
            if (d.state == DownloadItem.RUNNING) {
                if (!d.note.isEmpty()) status = d.note + " · " + status;
                status += " · " + size(d.speed) + "/s";
                if (total > 0 && d.speed > 0) status += " · " + DateUtils.formatElapsedTime(Math.max(0, total - got) / d.speed) + " left";
            } else if (d.state == DownloadItem.QUEUED) {
                status = "Waiting…";
            } else if (d.state == DownloadItem.FAILED) {
                status = d.error;
            }
        }
        v.status.setText(status);
        // a stream has no total size, only a count of segments
        double fraction = DownloadItem.HLS.equals(d.kind) ? d.fraction : total > 0 ? got / (double) total : -1;
        v.bar.setIndeterminate(fraction < 0 && d.state == DownloadItem.RUNNING);
        v.bar.setProgress((int) (Math.max(0, fraction) * 1000));
    }

    private String size(long bytes) {
        return Formatter.formatShortFileSize(this, Math.max(0, bytes));
    }
}

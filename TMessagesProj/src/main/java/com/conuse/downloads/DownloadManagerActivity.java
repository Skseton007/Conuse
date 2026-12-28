/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.downloads;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.List;

/**
 * Download manager: every running and finished download and upload, with progress, speed,
 * time left, and pause / resume / cancel. Data comes from {@link TransferTracker}.
 */
public class DownloadManagerActivity extends BaseFragment implements TransferTracker.Listener {

    private static final int MENU_CLEAR = 1;

    private LinearLayout list;
    private TextView summary;
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            rebuild();
            AndroidUtilities.runOnUIThread(this, 1000);
        }
    };

    @Override
    public boolean onFragmentCreate() {
        TransferTracker.getInstance().importRecentDownloads();
        TransferTracker.getInstance().addListener(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        TransferTracker.getInstance().removeListener(this);
        AndroidUtilities.cancelRunOnUIThread(ticker);
        super.onFragmentDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.cancelRunOnUIThread(ticker);
        ticker.run();
    }

    @Override
    public void onPause() {
        super.onPause();
        AndroidUtilities.cancelRunOnUIThread(ticker);
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(com.conuse.ui.L.t("Downloads · all IDs", "Downloads · सारे IDs"));
        actionBar.createMenu().addItem(MENU_CLEAR, R.drawable.msg_clear).setContentDescription(context.getString(R.string.conuse_dm_clear_finished));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_CLEAR) {
                    TransferTracker.getInstance().clearFinished();
                }
            }
        });

        ScrollView scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(content, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        summary = new TextView(context);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        summary.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        summary.setTypeface(AndroidUtilities.bold());
        summary.setPadding(dp(18), dp(14), dp(18), dp(6));
        content.addView(summary, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView browserLink = new TextView(context);
        browserLink.setText("Browser downloads  ›");
        browserLink.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        browserLink.setTextColor(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhiteBlueText));
        browserLink.setPadding(AndroidUtilities.dp(21), AndroidUtilities.dp(14), AndroidUtilities.dp(21), AndroidUtilities.dp(14));
        browserLink.setOnClickListener(v -> context.startActivity(new android.content.Intent(context, com.conuse.browser.ui.DownloadsActivity.class)));
        content.addView(browserLink, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        fragmentView = scrollView;
        shown = null;
        rebuild();
        return fragmentView;
    }

    @Override
    public void onTransfersChanged() {
        rebuild();
    }

    private String shown;
    private final List<ProgressBar> bars = new java.util.ArrayList<>();
    private final List<TextView> statuses = new java.util.ArrayList<>();

    private void rebuild() {
        if (list == null || getParentActivity() == null) {
            return;
        }
        Context context = getParentActivity();
        List<TransferTracker.Item> items = TransferTracker.getInstance().snapshot();
        int active = 0;
        double speed = 0;
        for (TransferTracker.Item item : items) {
            if (item.state == TransferTracker.State.RUNNING) {
                active++;
                speed += item.currentSpeed();
            }
        }
        summary.setText(context.getString(R.string.conuse_dm_summary, active, AndroidUtilities.formatFileSize((long) speed) + "/s"));

        // only numbers changed: write them into the rows; building every row anew each second cost battery
        // and could swallow a tap on Pause
        StringBuilder now = new StringBuilder("v");
        for (TransferTracker.Item item : items) {
            now.append(item.key).append('|').append(item.state).append('|').append(item.title).append('|').append(item.canPause())
                    .append(item.canResume()).append(item.canCancel()).append('\n');
        }
        if (now.toString().equals(shown) && bars.size() == items.size()) {
            for (int i = 0; i < items.size(); i++) {
                bars.get(i).setProgress(items.get(i).progressPercent());
                String text = statusText(context, items.get(i));
                if (!text.contentEquals(statuses.get(i).getText())) {
                    statuses.get(i).setText(text);
                }
            }
            return;
        }
        shown = now.toString();
        bars.clear();
        statuses.clear();
        list.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText(context.getString(R.string.conuse_dm_empty));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            empty.setPadding(dp(24), dp(48), dp(24), dp(48));
            list.addView(empty, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            return;
        }
        for (TransferTracker.Item item : items) {
            list.addView(createRow(context, item), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 10, 4, 10, 4));
        }
    }

    private View createRow(Context context, TransferTracker.Item item) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(8));
        row.setBackground(Theme.createRoundRectDrawable(dp(12), Theme.getColor(Theme.key_windowBackgroundWhite)));

        TextView title = new TextView(context);
        title.setText((item.upload ? "↑ " : "↓ ") + (item.title != null ? item.title : ""));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        title.setTypeface(AndroidUtilities.bold());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        row.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(item.progressPercent());
        int color = item.state == TransferTracker.State.FAILED ? Theme.getColor(Theme.key_text_RedRegular) : Theme.getColor(Theme.key_featuredStickers_addButton);
        bar.setProgressTintList(ColorStateList.valueOf(color));
        bars.add(bar);
        row.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8, 0, 8, 0, 4));

        TextView status = new TextView(context);
        status.setText(statusText(context, item));
        row.addView(idLine(context, item), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        if (item.state == TransferTracker.State.DONE && item.parent instanceof org.telegram.messenger.MessageObject) {
            row.setOnClickListener(v -> open((org.telegram.messenger.MessageObject) item.parent));
        }
        status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        status.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        statuses.add(status);
        row.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (item.upload && item.state == TransferTracker.State.PAUSED) {
            TextView note = new TextView(context);
            note.setText(context.getString(R.string.conuse_dm_upload_paused_note));
            note.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            note.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            row.addView(note, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        }

        LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        if (item.canPause()) {
            buttons.addView(button(context, R.string.conuse_dm_pause, false, () -> TransferTracker.getInstance().pause(item)));
        }
        if (item.canResume()) {
            buttons.addView(button(context, R.string.conuse_dm_resume, false, () -> TransferTracker.getInstance().resume(item)));
        }
        if (item.canCancel()) {
            buttons.addView(button(context, R.string.conuse_dm_cancel, true, () -> TransferTracker.getInstance().cancel(item)));
        }
        if (buttons.getChildCount() > 0) {
            row.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        }
        return row;
    }

    /** Which ID this file belongs to. */
    private TextView idLine(Context context, TransferTracker.Item item) {
        org.telegram.tgnet.TLRPC.User user = org.telegram.messenger.UserConfig.getInstance(item.account).getCurrentUser();
        TextView id = new TextView(context);
        id.setText(user == null ? "ID " + (item.account + 1) : org.telegram.messenger.UserObject.getUserName(user));
        id.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        id.setSingleLine(true);
        id.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        return id;
    }

    private void open(org.telegram.messenger.MessageObject message) {
        if (getParentActivity() != null && !AndroidUtilities.openForView(message, getParentActivity(), getResourceProvider(), false)) {
            android.widget.Toast.makeText(getParentActivity(), com.conuse.ui.L.t("The file is no longer on this phone.", "यह file अब phone में नहीं है।"),
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private View button(Context context, int textRes, boolean destructive, Runnable action) {
        TextView button = new TextView(context);
        button.setText(context.getString(textRes));
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        button.setTypeface(AndroidUtilities.bold());
        button.setTextColor(Theme.getColor(destructive ? Theme.key_text_RedRegular : Theme.key_windowBackgroundWhiteBlueText4));
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector)));
        button.setOnClickListener(v -> {
            action.run();
            rebuild();
        });
        button.setLayoutParams(new LinearLayout.LayoutParams(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        return button;
    }

    private static String statusText(Context context, TransferTracker.Item item) {
        String sizes = AndroidUtilities.formatFileSize(item.loaded) + " / " + AndroidUtilities.formatFileSize(item.total);
        switch (item.state) {
            case RUNNING: {
                StringBuilder sb = new StringBuilder(sizes).append(" · ").append(item.progressPercent()).append('%');
                if (item.currentSpeed() >= 1) {
                    sb.append(" · ").append(AndroidUtilities.formatFileSize((long) item.currentSpeed())).append("/s");
                }
                long eta = item.etaSeconds();
                if (eta >= 0) {
                    sb.append(" · ").append(context.getString(R.string.conuse_dm_left, formatDuration(eta)));
                }
                return sb.toString();
            }
            case PAUSED:
                return sizes + " · " + context.getString(R.string.conuse_dm_state_paused);
            case DONE:
                return AndroidUtilities.formatFileSize(item.total) + " · " + context.getString(R.string.conuse_dm_state_done);
            case FAILED:
                return sizes + " · " + context.getString(R.string.conuse_dm_state_failed);
            default:
                return context.getString(R.string.conuse_dm_state_cancelled);
        }
    }

    static String formatDuration(long seconds) {
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + "m " + (seconds % 60) + "s";
        }
        return (minutes / 60) + "h " + (minutes % 60) + "m";
    }
}

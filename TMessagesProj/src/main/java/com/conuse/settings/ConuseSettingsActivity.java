/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.settings;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.conuse.about.AboutConuseActivity;
import com.conuse.ai.ui.AiSettingsActivity;
import com.conuse.downloads.DownloadManagerActivity;
import com.conuse.transfer.TransferSettings;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SlideChooseView;

/**
 * Settings > Conuse: home for all Conuse-only settings. Later phases add their sections here
 * (AI engine, channel tools, scheduler, backup, app lock, theme, browser).
 */
public class ConuseSettingsActivity extends BaseFragment {

    private TextView parallelHeader;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(context.getString(R.string.conuse_settings_title));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        ScrollView scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(content, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        // Downloads and uploads
        LinearLayout transfers = card(context, content);
        transfers.addView(header(context, context.getString(R.string.conuse_settings_transfers_header)));
        parallelHeader = new TextView(context);
        parallelHeader.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        parallelHeader.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        parallelHeader.setPadding(dp(21), dp(4), dp(21), 0);
        transfers.addView(parallelHeader, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        updateParallelHeader(context);

        int count = TransferSettings.MAX - TransferSettings.MIN + 1;
        String[] options = new String[count];
        for (int i = 0; i < count; i++) {
            options[i] = String.valueOf(TransferSettings.MIN + i);
        }
        SlideChooseView slider = new SlideChooseView(context);
        slider.setOptions(TransferSettings.getParallelConnections() - TransferSettings.MIN, options);
        slider.setCallback(index -> {
            TransferSettings.setParallelConnections(TransferSettings.MIN + index);
            updateParallelHeader(context);
        });
        transfers.addView(slider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        content.addView(info(context, context.getString(R.string.conuse_settings_parallel_info)));
        content.addView(info(context, context.getString(R.string.conuse_settings_parallel_info_hinglish)));

        // Telegram | Browser switcher position (update Phase 10)
        LinearLayout switcher = card(context, content);
        switcher.addView(header(context, context.getString(R.string.conuse_switcher_title)));
        // 2026-12-15: two buttons instead of a slider; same saved value (switcher_bottom), changes at once
        switcher.addView(positionButtons(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        content.addView(info(context, context.getString(R.string.conuse_switcher_info)));

        // Accounts: order and default (update Phase 8)
        LinearLayout accounts = card(context, content);
        accounts.addView(header(context, context.getString(R.string.conuse_acc_title)));
        accounts.addView(row(context, context.getString(R.string.conuse_acc_row), R.drawable.msg_contacts, false,
                () -> presentFragment(new com.conuse.accounts.AccountsActivity())));

        // Battery (2026-12-10): background connection when there is no push
        LinearLayout battery = card(context, content);
        battery.addView(header(context, context.getString(R.string.conuse_battery_section)));
        battery.addView(com.conuse.ui.Ui.check(context, context.getString(R.string.conuse_keepalive_switch),
                com.conuse.push.KeepAlive.pushWorks() ? context.getString(R.string.conuse_keepalive_push_ok) : null,
                com.conuse.push.KeepAlive.isEnabled(), true,
                on -> com.conuse.push.KeepAlive.setEnabled(context, on)));
        battery.addView(com.conuse.ui.Ui.check(context, com.conuse.ui.L.t("Save mobile data", "मोबाइल डेटा बचाएँ"),
                com.conuse.ui.L.t("Fewer automatic downloads, videos play on tap, YouTube up to 480p", "कम अपने-आप डाउनलोड, वीडियो टैप पर चलें, YouTube 480p तक"),
                com.conuse.battery.DataSaver.isOn(), false,
                com.conuse.battery.DataSaver::setOn));
        content.addView(info(context, context.getString(R.string.conuse_keepalive_info)));
        content.addView(info(context, context.getString(R.string.conuse_keepalive_info_hinglish)));

        // Storage (2026-12-12): Clear cache once a day by itself (com.conuse.storage.DailyCacheClean)
        LinearLayout storage = card(context, content);
        storage.addView(header(context, "Storage"));
        org.telegram.ui.Cells.TextCheckCell daily = com.conuse.ui.Ui.check(context, "Clear cache every day",
                cacheLine(), com.conuse.storage.DailyCacheClean.isOn(), true,
                on -> com.conuse.storage.DailyCacheClean.setOn(on));
        storage.addView(daily);
        storage.addView(row(context, "Clear cache now", R.drawable.msg_clearcache, false,
                () -> com.conuse.storage.DailyCacheClean.run(freed -> {
                    android.widget.Toast.makeText(context, freed < 0
                            ? "A download or upload is running. Try again when it ends."
                            : "Cache cleared: " + AndroidUtilities.formatFileSize(freed) + " freed",
                            android.widget.Toast.LENGTH_SHORT).show();
                    daily.setTextAndValueAndCheck("Clear cache every day", cacheLine(),
                            com.conuse.storage.DailyCacheClean.isOn(), true, true);
                })));
        content.addView(info(context, "Once a day, when you open Conuse, it clears the cache: saved photos, videos, files, "
                + "voice messages and stickers that were downloaded (the same as Data and Storage → Clear cache). "
                + "Chats, contacts, CRM, quick replies and settings stay. Media downloads again when you open it. "
                + "It waits while a download or upload runs."));

        // Chats (2026-12-12): hide stories everywhere
        LinearLayout chats = card(context, content);
        chats.addView(header(context, "Chats"));
        chats.addView(com.conuse.ui.Ui.check(context, "Hide stories",
                "No stories row, no rings around photos, no story camera. Stories are not downloaded.",
                com.conuse.look.HideStories.on(), false,
                on -> com.conuse.look.HideStories.set(on)));
        content.addView(info(context, "Pins: pin as many chats as you like (channels, groups, people, bots). "
                + "The first ones are pinned on Telegram as usual. Pins past Telegram's limit are kept on this phone "
                + "and sit right under them. Hide stories and phone pins are in your Conuse backup."));

        // Auto-reply and AI (Phase 3)
        LinearLayout ai = card(context, content);
        ai.addView(header(context, context.getString(R.string.conuse_ai_section)));
        ai.addView(row(context, context.getString(R.string.conuse_ai_row), R.drawable.msg_bots, false,
                () -> presentFragment(new AiSettingsActivity())));

        // Channel tools (Phase 4)
        LinearLayout channels = card(context, content);
        channels.addView(header(context, context.getString(R.string.conuse_ch_section)));
        channels.addView(row(context, context.getString(R.string.conuse_ch_row), R.drawable.msg_channel, false,
                () -> presentFragment(new com.conuse.channels.ui.ChannelToolsActivity())));

        // Scheduler, templates, backup, app lock, theme (Phase 5)
        LinearLayout tools = card(context, content);
        tools.addView(header(context, context.getString(R.string.conuse_tools_section)));
        tools.addView(row(context, context.getString(R.string.conuse_sch_title), R.drawable.msg_calendar2, true,
                () -> presentFragment(new com.conuse.schedule.ui.SchedulerActivity())));
        tools.addView(row(context, context.getString(R.string.conuse_tpl_title), R.drawable.msg_saved, true,
                () -> presentFragment(new com.conuse.schedule.ui.TemplatesActivity())));
        tools.addView(row(context, context.getString(R.string.conuse_bak_title), R.drawable.msg_download, true,
                () -> presentFragment(new com.conuse.backup.BackupActivity())));
        tools.addView(row(context, context.getString(R.string.conuse_lock_title), R.drawable.msg_permissions, true,
                () -> presentFragment(new com.conuse.security.AppLockActivity())));
        tools.addView(row(context, context.getString(R.string.conuse_look_title), R.drawable.msg_palette, false,
                () -> presentFragment(new com.conuse.look.LookActivity())));

        // Browser and YouTube section (Phase 6)
        LinearLayout browser = card(context, content);
        browser.addView(header(context, context.getString(R.string.conuse_br_section)));
        browser.addView(row(context, context.getString(R.string.conuse_br_open), R.drawable.msg_language, true,
                () -> com.conuse.browser.ui.BrowserHostActivity.open(context, null)));
        browser.addView(row(context, context.getString(R.string.conuse_yt_title), R.drawable.msg_videocall, true,
                () -> com.conuse.browser.ui.BrowserHostActivity.open(context, com.conuse.browser.BrowserStore.YOUTUBE_URL)));
        browser.addView(row(context, context.getString(R.string.conuse_br_settings), R.drawable.msg_settings, false,
                () -> context.startActivity(new android.content.Intent(context, com.conuse.browser.ui.BrowserPrefsActivity.class))));

        // More
        LinearLayout more = card(context, content);
        more.addView(header(context, context.getString(R.string.conuse_settings_other_header)));
        more.addView(row(context, context.getString(R.string.conuse_download_manager), R.drawable.msg_download, true,
                () -> presentFragment(new DownloadManagerActivity())));
        more.addView(row(context, context.getString(R.string.conuse_about_row), R.drawable.msg_info, false,
                () -> presentFragment(new AboutConuseActivity())));

        fragmentView = scrollView;
        return fragmentView;
    }

    private void updateParallelHeader(Context context) {
        if (parallelHeader != null) {
            parallelHeader.setText(context.getString(R.string.conuse_settings_parallel, TransferSettings.getParallelConnections()));
        }
    }

    private static LinearLayout card(Context context, LinearLayout parent) {
        return com.conuse.ui.Ui.card(context, parent); // CRM style: rounded card; Classic: full width
    }

    /** "Top" | "Bottom": two buttons; a tap moves the switcher at once, the active one is filled. */
    private static LinearLayout positionButtons(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(17), dp(4), dp(17), dp(12));
        TextView[] buttons = new TextView[2];
        Runnable paint = () -> {
            boolean bottom = com.conuse.ui.AppTabs.atBottom();
            styleChoice(buttons[0], !bottom);
            styleChoice(buttons[1], bottom);
        };
        buttons[0] = choice(context, com.conuse.ui.L.t(context.getString(R.string.conuse_switcher_top), "ऊपर"), () -> {
            com.conuse.ui.AppTabs.setAtBottom(false);
        });
        buttons[1] = choice(context, com.conuse.ui.L.t(context.getString(R.string.conuse_switcher_bottom), "नीचे"), () -> {
            com.conuse.ui.AppTabs.setAtBottom(true);
        });
        for (TextView b : buttons) {
            View.OnClickListener inner = (View.OnClickListener) b.getTag();
            b.setOnClickListener(v -> {
                inner.onClick(v);
                paint.run();
            });
        }
        paint.run();
        row.addView(buttons[0], LayoutHelper.createLinear(0, 40, 1f, 4, 0, 4, 0));
        row.addView(buttons[1], LayoutHelper.createLinear(0, 40, 1f, 4, 0, 4, 0));
        return row;
    }

    private static TextView choice(Context context, String text, Runnable onTap) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        t.setTag((View.OnClickListener) v -> onTap.run());
        return t;
    }

    private static void styleChoice(TextView t, boolean active) {
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setCornerRadius(dp(20));
        if (active) {
            shape.setColor(accent);
            t.setTextColor(com.conuse.ui.AppTabs.onColor(accent));
            t.setTypeface(AndroidUtilities.bold());
        } else {
            shape.setColor(Theme.multAlpha(text, 0.06f));
            shape.setStroke(dp(1), Theme.multAlpha(text, 0.12f));
            t.setTextColor(text);
            t.setTypeface(null);
        }
        t.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Theme.multAlpha(active ? 0xFFFFFFFF : text, 0.16f)), shape, null));
        t.setContentDescription(t.getText() + (active ? ", selected" : ""));
    }

    /** "Last: 2 hours ago · 120 MB freed" under the daily Clear cache switch. */
    private static String cacheLine() {
        long last = com.conuse.storage.DailyCacheClean.lastClean();
        if (last <= 0) {
            return "Not run yet. Runs 30 seconds after you open Conuse, once a day.";
        }
        long now = System.currentTimeMillis();
        CharSequence when = now - last < 60_000 ? "just now"
                : android.text.format.DateUtils.getRelativeTimeSpanString(last, now, android.text.format.DateUtils.MINUTE_IN_MILLIS);
        return "Last: " + when
                + " · " + AndroidUtilities.formatFileSize(com.conuse.storage.DailyCacheClean.lastFreedBytes()) + " freed";
    }

    private static TextView header(Context context, String text) {
        TextView header = new TextView(context);
        header.setText(text);
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        header.setPadding(dp(21), dp(14), dp(21), dp(8));
        return header;
    }

    private static TextView info(Context context, String text) {
        TextView info = new TextView(context);
        info.setText(text);
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        info.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText4));
        info.setPadding(dp(21), dp(10), dp(21), dp(2));
        return info;
    }

    private static View row(Context context, String text, int icon, boolean divider, Runnable onClick) {
        TextCell cell = new TextCell(context);
        cell.setTextAndIcon(text, icon, divider);
        cell.setBackground(Theme.getSelectorDrawable(true));
        cell.setOnClickListener(v -> onClick.run());
        return cell;
    }
}

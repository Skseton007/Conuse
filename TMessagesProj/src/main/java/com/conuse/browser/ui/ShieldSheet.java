/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.ext.ExtensionUi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Shield panel for the current site: how many trackers/ads Gecko's tracking protection blocked,
 * one switch to turn the shield off for this site (remembered per site), and a button to open
 * uBlock Origin's own panel (its counter and its per-site power button).
 */
final class ShieldSheet extends Dialog {

    ShieldSheet(BrowserHostActivity host) {
        super(host, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Tabs.Tab tab = Tabs.current();
        BrowserEngine e = tab == null ? null : tab.engine;
        String host_ = e == null || tab.newTabPage ? "" : UrlInput.host(e.url());

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        bg.setColor(Theme.getColor(Theme.key_dialogBackground));
        root.setBackground(bg);
        root.setPadding(0, dp(16), 0, dp(12));

        TextView title = new TextView(host);
        title.setText(host_.isEmpty() ? "Shield" : host_);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        title.setGravity(Gravity.CENTER);
        root.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 4));

        int blocked = e == null ? 0 : e.blockedCount();
        TextView count = new TextView(host);
        count.setText(blocked + "");
        count.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 40);
        count.setTypeface(AndroidUtilities.bold());
        count.setTextColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        count.setGravity(Gravity.CENTER);
        root.addView(count, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        TextView countLabel = new TextView(host);
        countLabel.setText("trackers and ads blocked on this page");
        countLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        countLabel.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        countLabel.setGravity(Gravity.CENTER);
        root.addView(countLabel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 12));

        if (!host_.isEmpty()) {
            boolean on = BrowserStore.shield() && !BrowserDb.get().siteFlag(e.profile(), host_, "shield_off");
            TextCheckCell cell = new TextCheckCell(host);
            cell.setTextAndValueAndCheck("Shield for this site", on ? "Trackers and ads are blocked" : "Off for this site (exception)", on, true, false);
            cell.setEnabled(BrowserStore.shield(), null);
            cell.setOnClickListener(v -> {
                boolean now = !cell.isChecked();
                cell.setChecked(now);
                cell.setTextAndValueAndCheck("Shield for this site", now ? "Trackers and ads are blocked" : "Off for this site (exception)", now, true, false);
                e.setShieldForSite(now);
                host.onShieldChanged();
            });
            root.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            if (!BrowserStore.shield()) {
                TextView off = new TextView(host);
                off.setText("Shield is off for all sites in Browser settings.");
                off.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                off.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
                root.addView(off, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 8));
            }
        }

        TextView note = new TextView(host);
        note.setText("Ads are removed by uBlock Origin; its counter and its own per-site switch are in its panel.");
        note.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        note.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        root.addView(note, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 8, 21, 8));

        LinearLayout buttons = new LinearLayout(host);
        buttons.setGravity(Gravity.CENTER);
        if (e != null && !tab.newTabPage) {
            TextView ub = button(host, "uBlock Origin panel");
            ub.setOnClickListener(v -> {
                dismiss();
                ExtensionUi.openActionPopup(host, com.conuse.browser.engine.gecko.GeckoHost.UBLOCK_ID, e);
            });
            buttons.addView(ub, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40, 0, 0, 8, 0));
        }
        TextView settings = button(host, "Shield settings");
        settings.setOnClickListener(v -> {
            dismiss();
            host.startActivity(new Intent(host, BrowserPrefsActivity.class));
        });
        buttons.addView(settings, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40));
        root.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 12, 8, 12, 4));

        setContentView(root);
        Window w = getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
        setCanceledOnTouchOutside(true);
    }

    private static TextView button(BrowserHostActivity host, String text) {
        TextView t = new TextView(host);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTypeface(AndroidUtilities.bold());
        t.setTextColor(0xffffffff);
        GradientDrawable b = new GradientDrawable();
        b.setCornerRadius(dp(20));
        b.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        t.setBackground(b);
        return t;
    }
}

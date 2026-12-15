/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Dialog;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

/** Tab grid with thumbnails: switch, close, close all, new tab; normal and incognito tabs apart. */
final class TabSwitcher extends Dialog {

    private final BrowserHostActivity host;
    private boolean incognito;
    private final LinearLayout grid;
    private final TextView normalTab, privateTab;

    TabSwitcher(BrowserHostActivity host) {
        super(host, android.R.style.Theme_DeviceDefault_NoActionBar);
        this.host = host;
        Tabs.Tab cur = Tabs.current();
        incognito = cur != null && cur.incognito();
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(host);
        header.setGravity(Gravity.CENTER);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        normalTab = segment("Tabs");
        privateTab = segment("Incognito");
        normalTab.setOnClickListener(v -> {
            incognito = false;
            fill();
        });
        privateTab.setOnClickListener(v -> {
            incognito = true;
            fill();
        });
        header.addView(normalTab, LayoutHelper.createLinear(0, 38, 1f, 0, 0, 4, 0));
        header.addView(privateTab, LayoutHelper.createLinear(0, 38, 1f, 4, 0, 0, 0));
        root.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(host);
        grid = new LinearLayout(host);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(8), dp(4), dp(8), dp(8));
        scroll.addView(grid);
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(host);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bottom.setPadding(dp(8), 0, dp(8), 0);
        TextView closeAll = textButton("Close all");
        closeAll.setOnClickListener(v -> confirmCloseAll());
        bottom.addView(closeAll, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 48));
        bottom.addView(new FrameLayout(host), LayoutHelper.createLinear(0, 1, 1f));
        ImageView plus = new ImageView(host);
        plus.setImageResource(R.drawable.conuse_ic_tab_new);
        plus.setScaleType(ImageView.ScaleType.CENTER);
        plus.setColorFilter(0xffffffff);
        GradientDrawable fab = new GradientDrawable();
        fab.setShape(GradientDrawable.OVAL);
        fab.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        plus.setBackground(fab);
        plus.setOnClickListener(v -> {
            dismiss();
            host.newTab(incognito);
        });
        bottom.addView(plus, LayoutHelper.createLinear(44, 44));
        bottom.addView(new FrameLayout(host), LayoutHelper.createLinear(0, 1, 1f));
        TextView done = textButton("Done");
        done.setOnClickListener(v -> dismiss());
        bottom.addView(done, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 48));
        root.addView(bottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 60));

        setContentView(root);
        Window w = getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setStatusBarColor(Theme.getColor(Theme.key_windowBackgroundGray));
            w.setNavigationBarColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            AndroidUtilities.setLightStatusBar(w, AndroidUtilities.computePerceivedBrightness(Theme.getColor(Theme.key_windowBackgroundGray)) > 0.721f);
        }
        fill();
    }

    private TextView segment(String text) {
        TextView t = new TextView(host);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTypeface(AndroidUtilities.bold());
        return t;
    }

    private TextView textButton(String text) {
        TextView t = new TextView(host);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        t.setTextColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        t.setBackground(Theme.getSelectorDrawable(false));
        return t;
    }

    private void styleSegment(TextView t, boolean on, int count) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(19));
        bg.setColor(on ? Theme.getColor(Theme.key_featuredStickers_addButton) : Theme.getColor(Theme.key_windowBackgroundWhite));
        t.setBackground(bg);
        t.setTextColor(on ? 0xffffffff : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        String base = t == normalTab ? "Tabs" : "Incognito";
        t.setText(base + " (" + count + ")");
    }

    private void fill() {
        styleSegment(normalTab, !incognito, Tabs.count(false));
        styleSegment(privateTab, incognito, Tabs.count(true));
        grid.removeAllViews();
        List<Tabs.Tab> shown = new ArrayList<>();
        for (Tabs.Tab t : Tabs.list) {
            if (t.incognito() == incognito) shown.add(t);
        }
        if (shown.isEmpty()) {
            TextView empty = new TextView(host);
            empty.setText(incognito ? "No incognito tabs. Tap + to open one." : "No tabs. Tap + to open one.");
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            empty.setPadding(0, dp(80), 0, 0);
            grid.addView(empty);
            return;
        }
        LinearLayout row = null;
        for (int i = 0; i < shown.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(host);
                grid.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 210));
            }
            row.addView(card(shown.get(i)), LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 4, 4, 4, 4));
        }
        if (shown.size() % 2 == 1 && row != null) {
            row.addView(new FrameLayout(host), LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 4, 4, 4, 4));
        }
    }

    private FrameLayout card(Tabs.Tab t) {
        boolean selected = t == Tabs.current();
        FrameLayout card = new FrameLayout(host);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        if (selected) bg.setStroke(dp(2), Theme.getColor(Theme.key_featuredStickers_addButton));
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
            }
        });

        LinearLayout titleRow = new LinearLayout(host);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView favicon = new ImageView(host);
        favicon.setImageBitmap(SiteIcons.letter(t.url(), t.title(), 16));
        if (!t.newTabPage) {
            SiteIcons.load(t.url(), b -> {
                if (b != null) favicon.setImageBitmap(b);
            });
        }
        titleRow.addView(favicon, LayoutHelper.createLinear(16, 16, 8, 0, 6, 0));
        TextView title = new TextView(host);
        // update Phase 11: a sleeping tab looks dimmed and carries a "zzz" mark
        title.setText(t.engine.isSleeping() ? "zzz · " + t.title() : t.title());
        if (t.engine.isSleeping()) card.setAlpha(0.55f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        titleRow.addView(title, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        ImageView close = new ImageView(host);
        close.setImageResource(R.drawable.msg_close);
        close.setScaleType(ImageView.ScaleType.CENTER);
        close.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
        close.setOnClickListener(v -> {
            boolean wasCurrent = t == Tabs.current();
            Tabs.close(t);
            if (Tabs.list.isEmpty()) {
                dismiss();
                host.newTab(false);
                return;
            }
            if (wasCurrent) host.selectTab(Tabs.current());
            fill();
        });
        titleRow.addView(close, LayoutHelper.createLinear(32, 32));
        card.addView(titleRow, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 34, Gravity.TOP));

        ImageView thumb = new ImageView(host);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (t.thumb != null && !t.newTabPage) {
            thumb.setImageBitmap(t.thumb);
            thumb.setScaleType(ImageView.ScaleType.MATRIX);
            android.graphics.Matrix m = new android.graphics.Matrix();
            thumb.post(() -> {
                if (thumb.getWidth() > 0 && t.thumb != null) {
                    float s = thumb.getWidth() / (float) t.thumb.getWidth();
                    m.setScale(s, s);
                    thumb.setImageMatrix(m);
                }
            });
        } else {
            thumb.setImageBitmap(SiteIcons.letter(t.url(), t.title(), 48));
            thumb.setScaleType(ImageView.ScaleType.CENTER);
        }
        card.addView(thumb, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, 34, 0, 0));
        card.setOnClickListener(v -> {
            dismiss();
            host.selectTab(t);
        });
        return card;
    }

    private void confirmCloseAll() {
        int n = Tabs.count(incognito);
        if (n == 0) return;
        new AlertDialog.Builder(host)
                .setTitle("Close all " + (incognito ? "incognito " : "") + "tabs?")
                .setMessage(n + (n == 1 ? " tab" : " tabs") + " will be closed.")
                .setPositiveButton("Close all", (d, w) -> {
                    Tabs.closeAll(incognito);
                    if (Tabs.list.isEmpty()) {
                        dismiss();
                        host.newTab(false);
                    } else {
                        host.selectTab(Tabs.current());
                        fill();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

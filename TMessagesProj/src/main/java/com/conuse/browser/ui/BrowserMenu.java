/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.ext.ExtensionUi;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/** The ⋮ menu: navigation row, then a grid of page and browser actions, then extension buttons. */
final class BrowserMenu extends Dialog {

    private final BrowserHostActivity host;
    private final Tabs.Tab tab;

    BrowserMenu(BrowserHostActivity host) {
        super(host, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        this.host = host;
        this.tab = Tabs.current();
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        bg.setColor(Theme.getColor(Theme.key_dialogBackground));
        root.setBackground(bg);
        root.setPadding(0, dp(8), 0, dp(8));

        boolean page = tab != null && !tab.newTabPage;
        BrowserEngine e = tab == null ? null : tab.engine;

        LinearLayout nav = new LinearLayout(host);
        View back = navButton(R.drawable.msg_arrow_back, 0, page && e.canGoBack(), () -> e.goBack());
        View fwd = navButton(R.drawable.msg_arrow_back, 180, page && e.canGoForward(), () -> e.goForward());
        for (View v : new View[]{back, fwd}) { // long-press = this tab's history (update Phase 9.2)
            v.setLongClickable(page);
            v.setOnLongClickListener(x -> {
                dismiss();
                host.showTabHistory();
                return true;
            });
        }
        nav.addView(back, LayoutHelper.createLinear(0, 48, 1f));
        nav.addView(fwd, LayoutHelper.createLinear(0, 48, 1f));
        nav.addView(navButton(R.drawable.conuse_ic_refresh, 0, page, () -> e.reload()), LayoutHelper.createLinear(0, 48, 1f));
        boolean bookmarked = page && BrowserDb.get().findBookmark(e.profile(), e.url()) != 0;
        nav.addView(navButton(bookmarked ? R.drawable.conuse_ic_bookmark_filled : R.drawable.conuse_ic_bookmark, 0, page && !e.isIncognito(), this::toggleBookmark), LayoutHelper.createLinear(0, 48, 1f));
        nav.addView(navButton(R.drawable.msg_share, 0, page, () -> host.share(e.url(), e.title())), LayoutHelper.createLinear(0, 48, 1f));
        root.addView(nav);
        View div = new View(host);
        div.setBackgroundColor(Theme.getColor(Theme.key_divider));
        root.addView(div, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 0, 4, 0, 4));

        ScrollView scroll = new ScrollView(host);
        LinearLayout grid = new LinearLayout(host);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid);
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        Item[] items = {
                new Item(R.drawable.conuse_ic_tab_new, "New tab", true, () -> host.newTab(false)),
                new Item(R.drawable.conuse_ic_incognito, "Incognito tab", true, () -> host.newTab(true)),
                new Item(R.drawable.msg_recent, "History", true, () -> start(HistoryActivity.class)),
                new Item(R.drawable.conuse_ic_bookmark, "Bookmarks", true, () -> start(BookmarksActivity.class)),
                new Item(R.drawable.msg_download, "Downloads", true, host::openDownloads),
                new Item(R.drawable.msg_gallery, "Download media", page, () -> host.downloadMedia(e)),
                new Item(R.drawable.conuse_ic_extension, "Extensions", BrowserEngine.EngineFactory.usesGecko(), () -> start(com.conuse.browser.ext.ExtensionsActivity.class)),
                new Item(R.drawable.conuse_ic_desktop, page && e.isDesktopMode() ? "Mobile site" : "Desktop site", page, () -> e.setDesktopMode(!e.isDesktopMode())),
                new Item(R.drawable.msg_search, "Find in page", page, host::showFind),
                new Item(R.drawable.conuse_ic_pdf, "Save as PDF", page && e.supports(BrowserEngine.F_PDF), () -> PageTools.savePdf(host, e)),
                new Item(R.drawable.conuse_ic_print, "Print", page && e.supports(BrowserEngine.F_PDF), () -> PageTools.print(host, e)),
                new Item(R.drawable.conuse_ic_add_home, "Add to home screen", page, () -> PageTools.addToHome(host, e)),
                new Item(R.drawable.conuse_ic_reader, "Reader mode", page && e.supports(BrowserEngine.F_READER), e == null ? null : e::toggleReader),
                new Item(R.drawable.msg_fave, "Add to favourites", page && !e.isIncognito(), () -> NewTabPage.addCurrent(host, e.url(), e.title())),
                new Item(R.drawable.msg_contacts, "Profiles", true, () -> ProfilesDialog.show(host)),
                neverSleepItem(page, e),
                new Item(R.drawable.msg_settings, "Settings", true, () -> start(BrowserPrefsActivity.class)),
        };
        LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(host);
                grid.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }
            row.addView(cell(items[i]), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        }
        for (int j = items.length % 4; j != 0 && j < 4; j++) {
            row.addView(new FrameLayout(host), LayoutHelper.createLinear(0, 1, 1f));
        }
        if (page) {
            ExtensionUi.addActionButtons(host, grid, tab.engine, this::dismiss);
        }

        setContentView(root);
        Window w = getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.getDecorView().setPadding(0, 0, 0, 0);
        }
        setCanceledOnTouchOutside(true);
    }

    /** update Phase 11: keep this site always running (never paused or put to sleep). */
    private Item neverSleepItem(boolean page, BrowserEngine e) {
        String host = page ? com.conuse.browser.core.UrlInput.host(e.url()) : "";
        boolean on = !host.isEmpty() && com.conuse.browser.BrowserStore.neverSleeps(host);
        return new Item(R.drawable.msg_mute, on ? "Allow sleep for this site" : "Never sleep this site", page && !host.isEmpty(), () -> {
            com.conuse.browser.BrowserStore.setNeverSleep(host, !on);
            QuietTabs.apply();
            android.widget.Toast.makeText(this.host, on ? host + " can be paused again" : host + " will never be paused or put to sleep",
                    android.widget.Toast.LENGTH_SHORT).show();
        });
    }

    private static final class Item {
        final int icon;
        final String label;
        final boolean enabled;
        final Runnable action;

        Item(int icon, String label, boolean enabled, Runnable action) {
            this.icon = icon;
            this.label = label;
            this.enabled = enabled && action != null;
            this.action = action;
        }
    }

    private void start(Class<?> cls) {
        host.startActivity(new Intent(host, cls));
    }

    private void toggleBookmark() {
        if (tab == null) return;
        BrowserEngine e = tab.engine;
        long id = BrowserDb.get().findBookmark(e.profile(), e.url());
        if (id != 0) {
            BrowserDb.get().deleteBookmark(id);
            Toast.makeText(host, "Bookmark removed", Toast.LENGTH_SHORT).show();
        } else {
            BrowserDb.get().addBookmark(e.profile(), 0, TextUtils.isEmpty(e.title()) ? e.url() : e.title(), e.url(), false);
            Toast.makeText(host, "Bookmarked", Toast.LENGTH_SHORT).show();
        }
    }

    private View navButton(int icon, float rotation, boolean enabled, Runnable r) {
        ImageView v = new ImageView(host);
        v.setImageResource(icon);
        v.setRotation(rotation);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_dialogTextBlack), PorterDuff.Mode.SRC_IN));
        v.setAlpha(enabled ? 1f : 0.3f);
        v.setEnabled(enabled);
        v.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        v.setOnClickListener(x -> {
            dismiss();
            r.run();
        });
        return v;
    }

    private View cell(Item item) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(2), dp(10), dp(2), dp(10));
        box.setBackground(Theme.getSelectorDrawable(false));
        ImageView icon = new ImageView(host);
        icon.setImageResource(item.icon);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_dialogTextBlack), PorterDuff.Mode.SRC_IN));
        box.addView(icon, LayoutHelper.createLinear(28, 28));
        TextView label = new TextView(host);
        label.setText(item.label);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        label.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        box.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));
        box.setAlpha(item.enabled ? 1f : 0.35f);
        box.setEnabled(item.enabled);
        box.setOnClickListener(v -> {
            dismiss();
            item.action.run();
        });
        return box;
    }
}

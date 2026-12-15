/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.look;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.conuse.ui.Ui;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LauncherIconController;
import org.telegram.ui.ThemeActivity;

import java.util.List;

/** Theme: light/dark, main colour, app icon, reset to the default look. */
public class LookActivity extends BaseFragment implements org.telegram.messenger.NotificationCenter.NotificationCenterDelegate {

    /** Set when we changed the style / dark mode: redraw once Telegram has applied the new theme. */
    private boolean redrawWhenApplied;

    @Override
    public boolean onFragmentCreate() {
        org.telegram.messenger.NotificationCenter.getGlobalInstance().addObserver(this, org.telegram.messenger.NotificationCenter.didSetNewTheme);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        org.telegram.messenger.NotificationCenter.getGlobalInstance().removeObserver(this, org.telegram.messenger.NotificationCenter.didSetNewTheme);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == org.telegram.messenger.NotificationCenter.didSetNewTheme && redrawWhenApplied) {
            redrawWhenApplied = false;
            AndroidUtilities.cancelRunOnUIThread(fallbackRedraw);
            AndroidUtilities.runOnUIThread(this::redrawAll, 400); // after Telegram's own theme animation
        }
    }

    private final Runnable fallbackRedraw = () -> {
        redrawWhenApplied = false;
        redrawAll();
    };

    private void redrawAfterThemeChange() {
        redrawWhenApplied = true;
        AndroidUtilities.cancelRunOnUIThread(fallbackRedraw);
        AndroidUtilities.runOnUIThread(fallbackRedraw, 3000);
    }


    private LinearLayout card;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_look_title));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];
        content.addView(Ui.info(context, context.getString(R.string.conuse_look_info)));
        card = Ui.card(context, content);
        LinearLayout more = Ui.card(context, content);
        more.addView(Ui.row(context, context.getString(R.string.conuse_look_more), R.drawable.msg_palette, true,
                () -> presentFragment(new ThemeActivity(ThemeActivity.THEME_TYPE_BASIC))));
        more.addView(Ui.row(context, context.getString(R.string.conuse_look_reset), R.drawable.msg_retry, false, () -> {
            AlertDialog.Builder b = new AlertDialog.Builder(context);
            b.setTitle(context.getString(R.string.conuse_look_reset));
            b.setMessage(context.getString(R.string.conuse_look_reset_info));
            b.setPositiveButton(context.getString(R.string.conuse_look_reset_go), (d, w) -> {
                Look.reset();
                AndroidUtilities.runOnUIThread(() -> {
                    if (getParentActivity() != null) {
                        build(getParentActivity());
                    }
                }, 600);
            });
            b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
            showDialog(b.create());
        }));
        build(context);
        return fragmentView;
    }

    /** After a theme / style change: every open screen is drawn again with the new colours and shapes. */
    private void redrawAll() {
        if (getParentActivity() == null) {
            return;
        }
        if (getParentLayout() != null) {
            // true, true: this screen too (false skips the screen in front, which kept light cards with white text)
            getParentLayout().rebuildAllFragmentViews(true, true);
        } else {
            build(getParentActivity());
        }
    }

    private void build(Context context) {
        card.removeAllViews();
        if (AppStyle.isCrm()) {
            GradientDrawable cb = new GradientDrawable();
            cb.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            cb.setCornerRadius(dp(14));
            card.setBackground(cb);
        } else {
            card.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        }
        card.addView(Ui.header(context, context.getString(R.string.conuse_look_title)));
        // App style: the CRM's look for the whole app, or the classic look
        String[] styles = {"CRM style (rounded cards, iOS switches)", "Classic (the look before)"};
        card.addView(Ui.rowValue(context, "App style", AppStyle.isCrm() ? "CRM style" : "Classic", R.drawable.msg_palette, true, () -> {
            AlertDialog.Builder sb = new AlertDialog.Builder(context);
            sb.setTitle("App style");
            sb.setItems(styles, (d, which) -> {
                AppStyle.set(which == 0 ? AppStyle.CRM : AppStyle.CLASSIC);
                redrawAfterThemeChange();
            });
            showDialog(sb.create());
        }));
        card.addView(Ui.check(context, context.getString(R.string.conuse_look_dark), null, Look.isDark(), true, on -> {
            Look.setDark(on);
            redrawAfterThemeChange();
        }));

        List<Theme.ThemeAccent> accentList = Look.accents();
        if (!accentList.isEmpty()) {
            card.addView(Ui.small(context, context.getString(R.string.conuse_look_colour), Theme.getColor(Theme.key_windowBackgroundWhiteBlackText)));
        }
        HorizontalScrollView hs = new HorizontalScrollView(context);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(17), dp(8), dp(17), dp(10));
        int current = Look.currentAccentId();
        List<Theme.ThemeAccent> accents = Look.accents();
        for (Theme.ThemeAccent a : accents) {
            View dot = new View(context);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(a.accentColor == 0 ? Theme.getColor(Theme.key_featuredStickers_addButton) : a.accentColor | 0xFF000000);
            if (a.id == current) {
                g.setStroke(dp(3), Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            }
            dot.setBackground(g);
            dot.setOnClickListener(v -> {
                Look.setAccent(a.id);
                AndroidUtilities.runOnUIThread(() -> {
                    if (getParentActivity() != null) {
                        build(getParentActivity());
                    }
                }, 600);
            });
            row.addView(dot, LayoutHelper.createLinear(40, 40, 4, 0, 4, 0));
        }
        hs.addView(row);
        if (!accents.isEmpty()) { // CRM themes have no accents: no empty gap
            card.addView(hs, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        LauncherIconController.LauncherIcon icon = Look.currentIcon();
        card.addView(Ui.rowValue(context, context.getString(R.string.conuse_look_icon), org.telegram.messenger.LocaleController.getString(icon.title), R.drawable.msg_photos, false, () -> {
            List<LauncherIconController.LauncherIcon> icons = Look.icons(currentAccount);
            CharSequence[] names = new CharSequence[icons.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = org.telegram.messenger.LocaleController.getString(icons.get(i).title);
            }
            AlertDialog.Builder b = new AlertDialog.Builder(context);
            b.setTitle(context.getString(R.string.conuse_look_icon));
            b.setItems(names, (d, which) -> {
                Look.setIcon(icons.get(which));
                build(context);
            });
            showDialog(b.create());
        }));
    }
}

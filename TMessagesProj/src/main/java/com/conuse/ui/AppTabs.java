/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.ui.BrowserHostActivity;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;

import java.util.List;

/**
 * The two app tabs at the top of the screen: Telegram (left) and Browser (right). Each lives in its own
 * Android task inside the same app process, so switching never reloads anything: chats stay where they
 * were and pages, audio and video keep running. The launcher icon always opens Telegram.
 */
public final class AppTabs {

    public static final int HEIGHT_DP = 40;
    public static final String ACTION_SWITCH = "com.conuse.browser.SWITCH";

    private AppTabs() {
    }

    // ---- position: top (default) or bottom (update Phase 10), saved in conuse_look (in backups) ----

    public static boolean atBottom() {
        return org.telegram.messenger.ApplicationLoader.applicationContext
                .getSharedPreferences(com.conuse.look.Look.PREFS, android.content.Context.MODE_PRIVATE)
                .getBoolean("switcher_bottom", false);
    }

    /** Saves the position and moves the strip on the Telegram screen at once (the browser follows on its next resume). */
    public static void setAtBottom(boolean bottom) {
        org.telegram.messenger.ApplicationLoader.applicationContext
                .getSharedPreferences(com.conuse.look.Look.PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("switcher_bottom", bottom).apply();
        if (telegram != null) {
            telegram.apply();
        }
    }

    /**
     * The switcher (2026-12-15 redesign): two separate rounded buttons, "Telegram" and "Browser". One tap
     * switches; nothing scrolls, drags or swipes. The active one is filled with the accent colour. A small
     * "Update" badge sits at the end of the row only while a newer Conuse version exists.
     * colours: background, normal text, accent (fill of the active button).
     */
    public static LinearLayout strip(Activity a, boolean browserSelected, int bg, int text, int accent) {
        if (similar(accent, bg)) {
            accent = text; // e.g. classic blue action bar: a blue button would vanish, use the title colour
        }
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(bg);
        row.setPadding(dp(12), 0, dp(12), 0);
        row.addView(pill(a, "Telegram", !browserSelected, text, accent, () -> {
            if (browserSelected) switchToTelegram(a);
        }), LayoutHelper.createLinear(0, 30, 1f, Gravity.CENTER_VERTICAL, 0, 0, 4, 0));
        row.addView(pill(a, "Browser", browserSelected, text, accent, () -> {
            if (!browserSelected) switchToBrowser(a);
        }), LayoutHelper.createLinear(0, 30, 1f, Gravity.CENTER_VERTICAL, 4, 0, 0, 0));
        row.addView(com.conuse.update.UpdateBadge.create(a, text, accent),
                LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 26, Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
        return row;
    }

    private static boolean similar(int c1, int c2) {
        int d = Math.abs(((c1 >> 16) & 0xFF) - ((c2 >> 16) & 0xFF)) + Math.abs(((c1 >> 8) & 0xFF) - ((c2 >> 8) & 0xFF))
                + Math.abs((c1 & 0xFF) - (c2 & 0xFF));
        return d < 110;
    }

    /** Readable text colour on top of a fill colour. */
    public static int onColor(int fill) {
        return AndroidUtilities.computePerceivedBrightness(fill) > 0.72f ? 0xFF1C1C1E : 0xFFFFFFFF;
    }

    private static View pill(Activity a, String label, boolean selected, int text, int accent, Runnable click) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTypeface(selected ? AndroidUtilities.bold() : AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
        t.setTextColor(selected ? onColor(accent) : Theme.multAlpha(text, 0.72f));
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setCornerRadius(dp(15));
        shape.setColor(selected ? accent : Theme.multAlpha(text, 0.07f));
        t.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Theme.multAlpha(selected ? onColor(accent) : text, 0.16f)), shape, null));
        t.setContentDescription(label + (selected ? ", selected" : ""));
        t.setOnClickListener(v -> click.run());
        if (!selected && "Browser".equals(label)) {
            // Conuse battery: Firefox starts on the finger-down, a few hundred ms before the tap ends
            t.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    startBrowserEngine();
                }
                return false;
            });
        }
        return t;
    }

    /** Course Store button: start the browser engine early (finger-down). */
    public static void warmBrowserEngine() {
        startBrowserEngine();
    }

    // ---- switching (bring the other task to the front; start it only if it doesn't exist yet) ----

    private static boolean moveToFront(Activity a, Class<?> cls) {
        try {
            ActivityManager am = (ActivityManager) a.getSystemService(Activity.ACTIVITY_SERVICE);
            List<ActivityManager.AppTask> tasks = am.getAppTasks();
            for (ActivityManager.AppTask t : tasks) {
                ActivityManager.RecentTaskInfo info = t.getTaskInfo();
                ComponentName base = info.baseActivity != null ? info.baseActivity
                        : info.baseIntent != null ? info.baseIntent.getComponent() : null;
                if (base != null && cls.getName().equals(base.getClassName()) && info.numActivities > 0) {
                    t.moveToFront();
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static void switchToBrowser(Activity a) {
        if (moveToFront(a, BrowserHostActivity.class)) {
            a.overridePendingTransition(0, 0);
            return;
        }
        Intent i = new Intent(a, BrowserHostActivity.class).setAction(ACTION_SWITCH);
        a.startActivity(i, ActivityOptions.makeCustomAnimation(a, 0, 0).toBundle());
    }

    public static void switchToTelegram(Activity a) {
        if (moveToFront(a, LaunchActivity.class)) {
            a.overridePendingTransition(0, 0);
            return;
        }
        Intent i = new Intent(a, LaunchActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(i, ActivityOptions.makeCustomAnimation(a, 0, 0).toBundle());
    }

    // ---- Telegram side ----

    /**
     * Puts the strip above Telegram's screens: the content moves down by the strip height and the strip
     * (status bar + tabs, in the action bar colour) covers the space Telegram keeps for the status bar.
     */
    public static void installInTelegram(LaunchActivity a, FrameLayout frame, View content) {
        if (telegram != null) {
            org.telegram.messenger.NotificationCenter.getGlobalInstance().removeObserver(telegram, org.telegram.messenger.NotificationCenter.didSetNewTheme);
        }
        telegram = new TelegramStrip(a, frame, content);
        telegram.apply();
        // colours follow a theme change (dark mode, App style) without a restart
        org.telegram.messenger.NotificationCenter.getGlobalInstance().addObserver(telegram, org.telegram.messenger.NotificationCenter.didSetNewTheme);
        prewarmBrowser();
    }

    private static TelegramStrip telegram;

    /** The Telegram screen was closed: without this the strip kept the whole closed screen in memory. */
    public static void onTelegramDestroyed(LaunchActivity a) {
        if (telegram != null && telegram.activity == a) {
            org.telegram.messenger.NotificationCenter.getGlobalInstance().removeObserver(telegram, org.telegram.messenger.NotificationCenter.didSetNewTheme);
            telegram = null;
        }
    }

    /**
     * The strip on Telegram's side. Top: it covers the status bar area and the content moves down by
     * the strip height. Bottom: the strip is the lowest row, just above the system navigation bar;
     * Telegram's own bottom tabs and the message box sit above it. While the keyboard is open the
     * bottom strip steps aside, so the message box stays right on the keyboard.
     */
    private static final class TelegramStrip implements org.telegram.messenger.NotificationCenter.NotificationCenterDelegate {
        final LaunchActivity activity;
        final FrameLayout frame;
        final View content;
        FrameLayout holder;
        int navInset;
        boolean imeVisible;
        Boolean shownBottom;

        TelegramStrip(LaunchActivity a, FrameLayout frame, View content) {
            this.activity = a;
            this.frame = frame;
            this.content = content;
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (id == org.telegram.messenger.NotificationCenter.didSetNewTheme && !activity.isFinishing()) {
                apply();
            }
        }

        void apply() {
            boolean bottom = atBottom();
            if (holder != null) {
                frame.removeView(holder);
            }
            shownBottom = bottom;
            int bg = bottom ? Theme.getColor(Theme.key_windowBackgroundWhite) : Theme.getColor(Theme.key_actionBarDefault);
            int text = bottom ? Theme.getColor(Theme.key_windowBackgroundWhiteBlackText) : Theme.getColor(Theme.key_actionBarDefaultTitle);
            int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
            LinearLayout strip = strip(activity, false, bg, text, accent);
            holder = new FrameLayout(activity);
            holder.setBackgroundColor(bg);
            if (bottom) {
                View divider = new View(activity);
                divider.setBackgroundColor(Theme.getColor(Theme.key_divider));
                holder.addView(strip, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, HEIGHT_DP, Gravity.TOP));
                holder.addView(divider, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1, Gravity.TOP));
                frame.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(HEIGHT_DP) + navInset, Gravity.BOTTOM));
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(holder, (v, insets) -> {
                    int nav = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom;
                    boolean ime = insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime());
                    if (nav != navInset || ime != imeVisible) {
                        navInset = nav;
                        imeVisible = ime;
                        AndroidUtilities.runOnUIThread(this::layoutBottom);
                    }
                    return insets;
                });
                androidx.core.view.ViewCompat.requestApplyInsets(holder);
                layoutBottom();
            } else {
                holder.addView(strip, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, HEIGHT_DP, Gravity.BOTTOM));
                frame.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.statusBarHeight + dp(HEIGHT_DP), Gravity.TOP));
                setContentMargins(dp(HEIGHT_DP), 0);
                holder.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                    int want = AndroidUtilities.statusBarHeight + dp(HEIGHT_DP);
                    if (v.getHeight() != want && Boolean.FALSE.equals(shownBottom)) {
                        ViewGroup.LayoutParams p = v.getLayoutParams();
                        p.height = want;
                        v.setLayoutParams(p);
                    }
                });
            }
        }

        /** Bottom mode: strip height + navigation bar below it; hidden while the keyboard is up. */
        private void layoutBottom() {
            if (holder == null || !Boolean.TRUE.equals(shownBottom)) {
                return;
            }
            holder.setVisibility(imeVisible ? View.GONE : View.VISIBLE);
            ViewGroup.LayoutParams p = holder.getLayoutParams();
            int want = dp(HEIGHT_DP) + navInset;
            if (p.height != want) {
                p.height = want;
                holder.setLayoutParams(p);
            }
            setContentMargins(0, imeVisible ? 0 : dp(HEIGHT_DP));
        }

        private void setContentMargins(int top, int bottom) {
            ViewGroup.LayoutParams lp = content.getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams f = (FrameLayout.LayoutParams) lp;
                if (f.topMargin != top || f.bottomMargin != bottom) {
                    f.topMargin = top;
                    f.bottomMargin = bottom;
                    content.setLayoutParams(f);
                }
            }
        }
    }

    /** Browser used within this time = it is likely to be opened again soon, so warm it up early. */
    private static final long RECENT_BROWSER_USE_MS = 2 * 60 * 60 * 1000L;

    /** The browser screen calls this when it is shown. */
    public static void markBrowserUsed() {
        MessagesController.getGlobalMainSettings().edit().putLong("conuse_browser_last_use", System.currentTimeMillis()).apply();
    }

    /**
     * Battery (2026-12-10): Firefox used to start 2.5 s after every Telegram start, so its runtime, the
     * uBlock extension process and the crash helper ran even for people who only chat. Now it starts
     * early only when the browser was used in the last 2 hours; otherwise on the finger-down on the
     * Browser tab (or when a link opens the browser).
     */
    public static void prewarmBrowser() {
        if (!BrowserEngine.EngineFactory.usesGecko()) {
            return;
        }
        long last = MessagesController.getGlobalMainSettings().getLong("conuse_browser_last_use", 0);
        if (System.currentTimeMillis() - last > RECENT_BROWSER_USE_MS) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> Looper.myQueue().addIdleHandler(() -> {
            startBrowserEngine();
            return false;
        }), 2500);
    }

    private static void startBrowserEngine() {
        if (!BrowserEngine.EngineFactory.usesGecko()) {
            return;
        }
        try {
            com.conuse.browser.engine.gecko.GeckoHost.get();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }
}

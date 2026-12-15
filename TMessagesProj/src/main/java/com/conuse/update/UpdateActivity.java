/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.links.ConuseLinks;
import com.conuse.ui.L;
import com.conuse.ui.Ui;
import com.conuse.update.core.Release;
import com.conuse.update.core.UpdatePlan;
import com.conuse.update.core.Variant;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;

/**
 * Settings → Update: installed and latest version, What's New, "Check for update", "Update now"
 * (right APK for this phone, changeable), progress, the one-time "Install unknown apps" step, and
 * Rollback ("Install previous stable build").
 */
public class UpdateActivity extends BaseFragment {

    public static final String ACTION_OPEN = "com.conuse.OPEN_UPDATE";
    public static final String EXTRA_START = "start";

    private final boolean startOnOpen;
    private LinearLayout content;
    private String shownSignature = "";
    private TextView progressText;
    private ProgressBar progressBar;
    private final Runnable listener = this::refresh;

    public UpdateActivity() {
        this(false);
    }

    public UpdateActivity(boolean startDownload) {
        this.startOnOpen = startDownload;
    }

    /** From the badge, a notification or the browser: open this page (and start the download). */
    public static void openFrom(Activity a, boolean startDownload) {
        if (a instanceof LaunchActivity) {
            LaunchActivity la = (LaunchActivity) a;
            BaseFragment last = LaunchActivity.getLastFragment();
            if (last instanceof UpdateActivity) {
                if (startDownload) {
                    ((UpdateActivity) last).updateNow(Updates.plan().latest);
                }
                return;
            }
            la.presentFragment(new UpdateActivity(startDownload));
        } else {
            try {
                a.startActivity(new Intent(a, LaunchActivity.class).setAction(ACTION_OPEN).putExtra(EXTRA_START, startDownload)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignore) {
            }
        }
    }

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, L.t("Update", "अपडेट"));
        View[] out = new View[1];
        content = Ui.scroll(context, out);
        fragmentView = out[0];
        shownSignature = "";
        refresh();
        if (startOnOpen) {
            AndroidUtilities.runOnUIThread(() -> {
                UpdatePlan p = Updates.plan();
                if (p.available) {
                    updateNow(p.latest);
                } else {
                    Updates.check(true, null);
                }
            }, 300);
        } else if (System.currentTimeMillis() - Updates.lastCheck() > 10 * 60 * 1000L) {
            Updates.check(true, null);
        }
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        Updates.addListener(listener);
        shownSignature = ""; // "Install unknown apps" may have changed while away
        refresh();
        // came back from Android's "Install unknown apps" page with the permission: continue installing
        if (UpdateDownload.state == UpdateDownload.State.READY && UpdateDownload.canInstall(getParentActivity()) && waitingForPermission) {
            waitingForPermission = false;
            UpdateDownload.install(getParentActivity());
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        Updates.removeListener(listener);
    }

    private boolean waitingForPermission;

    private String signature() {
        UpdatePlan p = Updates.plan();
        return Updates.status() + "|" + Updates.isChecking() + "|" + (p.latest != null ? p.latest.versionCode : 0) + "|" + p.badge
                + "|" + (p.rollback != null ? p.rollback.versionCode : 0) + "|" + UpdateDownload.state + "|" + Updates.variant()
                + "|" + Updates.variantChoice() + "|" + UpdateDownload.canInstall(getContext()) + "|" + Updates.lastCheck() / 60000;
    }

    private void refresh() {
        if (content == null || getContext() == null) {
            return;
        }
        String sig = signature();
        if (sig.equals(shownSignature)) {
            updateProgress();
            return;
        }
        shownSignature = sig;
        build(getContext());
    }

    private void updateProgress() {
        if (progressText != null) {
            progressText.setText(UpdateDownload.percent() + "% · " + AndroidUtilities.formatFileSize(UpdateDownload.done)
                    + " / " + AndroidUtilities.formatFileSize(UpdateDownload.total));
        }
        if (progressBar != null) {
            progressBar.set(UpdateDownload.percent() / 100f);
        }
    }

    private void build(Context c) {
        content.removeAllViews();
        progressText = null;
        progressBar = null;
        UpdatePlan plan = Updates.plan();
        int installed = Updates.installedCode();

        // ---- this phone ----
        LinearLayout phone = Ui.card(c, content);
        phone.addView(Ui.header(c, L.t("Installed", "इंस्टॉल किया हुआ")));
        phone.addView(Ui.body(c, "Conuse " + Updates.installedName() + "  (" + L.t("build ", "बिल्ड ") + installed + ")"));
        Variant auto = Updates.autoVariant();
        phone.addView(Ui.small(c, L.t("This phone: ", "यह फ़ोन: ") + phoneLine() + "  →  " + auto.label,
                Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        phone.addView(Ui.small(c, L.t("Which APK to download:", "कौन सा APK डाउनलोड करें:"), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        phone.addView(variantRow(c, auto));

        // ---- updates ----
        LinearLayout up = Ui.card(c, content);
        up.addView(Ui.header(c, L.t("Updates", "अपडेट")));
        TextView status = Ui.body(c, Updates.isChecking() ? L.t("Checking GitHub…", "GitHub पर देख रहे हैं…") : Updates.statusText());
        up.addView(status);
        if (plan.latest != null) {
            Release.Asset a = plan.latest.apk(Updates.variant());
            up.addView(Ui.small(c, L.t("Latest: ", "नया: ") + "Conuse " + plan.latest.label() + "  (" + L.t("build ", "बिल्ड ") + plan.latest.versionCode + ")"
                    + (a != null ? " · " + AndroidUtilities.formatFileSize(a.size) : ""), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        }
        if (Updates.lastCheck() > 0) {
            up.addView(Ui.small(c, L.t("Last checked: ", "आख़िरी बार देखा: ") + DateUtils.getRelativeTimeSpanString(Updates.lastCheck()),
                    Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        }

        UpdateDownload.State st = UpdateDownload.state;
        if (st == UpdateDownload.State.DOWNLOADING || st == UpdateDownload.State.VERIFYING) {
            String what = UpdateDownload.release != null ? UpdateDownload.release.label() : "";
            up.addView(Ui.small(c, st == UpdateDownload.State.VERIFYING
                    ? L.t("Checking the file (SHA-256)…", "फ़ाइल जाँची जा रही है (SHA-256)…")
                    : L.t("Downloading ", "डाउनलोड हो रहा है ") + what + "…", Theme.getColor(Theme.key_windowBackgroundWhiteBlackText)));
            progressBar = new ProgressBar(c);
            up.addView(progressBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8, 21, 8, 21, 4));
            progressText = Ui.small(c, "", Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            up.addView(progressText);
            updateProgress();
            if (st == UpdateDownload.State.DOWNLOADING) {
                up.addView(Ui.buttonRow(c, Ui.button(c, L.t("Cancel", "रद्द करें"), false, UpdateDownload::cancel)));
            }
        } else if (st == UpdateDownload.State.READY) {
            up.addView(Ui.small(c, L.t("Downloaded and checked: ", "डाउनलोड और जाँच पूरी: ")
                    + (UpdateDownload.release != null ? UpdateDownload.release.label() : ""), 0xFF34C759));
            up.addView(Ui.buttonRow(c, Ui.button(c, L.t("Install", "इंस्टॉल करें"), true, this::install)));
        } else {
            if (st == UpdateDownload.State.FAILED && UpdateDownload.error != null && !UpdateDownload.error.isEmpty()) {
                up.addView(Ui.small(c, UpdateDownload.error, Theme.getColor(Theme.key_text_RedRegular)));
            }
            TextView check = Ui.button(c, Updates.isChecking() ? L.t("Checking…", "देख रहे हैं…") : L.t("Check for update", "अपडेट देखें"), false,
                    () -> Updates.check(true, () -> {
                        if (getParentActivity() != null && Updates.status() == Updates.Status.OK && !Updates.plan().available) {
                            Toast.makeText(getParentActivity(), L.t("You have the newest version.", "आपके पास सबसे नया वर्ज़न है।"), Toast.LENGTH_SHORT).show();
                        }
                    }));
            TextView now = Ui.button(c, L.t("Update now", "अभी अपडेट करें"), true, () -> updateNow(Updates.plan().latest));
            if (!plan.available) {
                now.setAlpha(0.4f);
                now.setOnClickListener(v -> Toast.makeText(c, plan.latest == null
                        ? L.t("No update to install yet.", "अभी इंस्टॉल करने को कोई अपडेट नहीं।")
                        : L.t("You have the newest version.", "आपके पास सबसे नया वर्ज़न है।"), Toast.LENGTH_SHORT).show());
            }
            up.addView(Ui.buttonRow(c, check, now));
        }
        if (plan.badge) {
            TextView hide = Ui.small(c, L.t("Hide the update badge for this version", "इस वर्ज़न के लिए अपडेट बैज छिपाएँ"),
                    Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
            hide.setPadding(dp(21), dp(4), dp(21), dp(10));
            hide.setOnClickListener(v -> Updates.dismissBadge());
            up.addView(hide);
        }
        content.addView(Ui.info(c, L.t("At the end Android shows its own “Install” screen: tap Install. Your chats, accounts and logins stay.",
                "आख़िर में Android अपनी “Install” स्क्रीन दिखाएगा: Install दबाएँ। आपकी चैट, अकाउंट और लॉगिन बने रहेंगे।")));

        // ---- one-time permission ----
        if (Build.VERSION.SDK_INT >= 26 && !UpdateDownload.canInstall(c)) {
            LinearLayout perm = Ui.card(c, content);
            perm.addView(Ui.header(c, L.t("One-time step", "सिर्फ़ एक बार")));
            perm.addView(Ui.body(c, L.t("Android must allow Conuse to install its own updates. Tap the button, switch on “Allow from this source”, then come back.",
                    "Android को Conuse को अपने अपडेट इंस्टॉल करने की अनुमति देनी होगी। बटन दबाएँ, “Allow from this source” चालू करें, फिर वापस आएँ।")));
            perm.addView(Ui.buttonRow(c, Ui.button(c, L.t("Allow installing updates", "अपडेट इंस्टॉल करने दें"), true, () -> {
                waitingForPermission = UpdateDownload.state == UpdateDownload.State.READY;
                UpdateDownload.openInstallPermission(getParentActivity());
            })));
        }

        // ---- what's new ----
        Release notesFrom = plan.latest != null ? plan.latest : UpdatePlan.byCode(Updates.releases(), installed);
        String notes = notesFrom != null ? WhatsNew.inAppPart(notesFrom.notes) : WhatsNew.bundled();
        if (notes != null && !notes.isEmpty()) {
            LinearLayout wn = Ui.card(c, content);
            wn.addView(Ui.header(c, L.t("What's New", "नया क्या है") + (notesFrom != null ? " · " + notesFrom.label() : "")));
            wn.addView(Ui.body(c, WhatsNew.plain(notes)));
        }

        // ---- rollback ----
        LinearLayout rb = Ui.card(c, content);
        rb.addView(Ui.header(c, L.t("Rollback (go back)", "रोलबैक (पिछला वर्ज़न)")));
        rb.addView(Ui.body(c, L.t("Android cannot install an older version over a newer one. So when a version has a problem, Conuse publishes a “rollback release”: "
                        + "the previous stable version, given a new, higher build number. It installs like a normal update and keeps your data.",
                "Android नए वर्ज़न के ऊपर पुराना वर्ज़न इंस्टॉल नहीं कर सकता। इसलिए जब किसी वर्ज़न में दिक्कत हो, Conuse एक “रोलबैक रिलीज़” निकालता है: "
                        + "पिछला स्थिर वर्ज़न, नए और बड़े बिल्ड नंबर के साथ। यह आम अपडेट की तरह इंस्टॉल होता है और आपका डेटा रहता है।")));
        if (plan.rollback != null) {
            String of = plan.rollback.rollbackOf.isEmpty() ? plan.rollback.label() : plan.rollback.rollbackOf;
            rb.addView(Ui.small(c, L.t("Available: previous stable build ", "उपलब्ध: पिछला स्थिर बिल्ड ") + of
                    + "  (" + L.t("build ", "बिल्ड ") + plan.rollback.versionCode + ")", Theme.getColor(Theme.key_windowBackgroundWhiteBlackText)));
            TextView go = Ui.button(c, L.t("Install previous stable build", "पिछला स्थिर बिल्ड इंस्टॉल करें"), false, () -> {
                if (!UpdateDownload.busy()) {
                    UpdateDownload.start(c, plan.rollback, Updates.variant(), true);
                }
            });
            rb.addView(Ui.buttonRow(c, go));
        } else {
            rb.addView(Ui.small(c, L.t("No rollback release right now — nothing to go back to.", "अभी कोई रोलबैक रिलीज़ नहीं है।"),
                    Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        }
        if (!plan.previous.isEmpty()) {
            rb.addView(Ui.small(c, L.t("Previous stable releases:", "पिछली स्थिर रिलीज़:"), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
            for (Release r : plan.previous) {
                String date = r.publishedAt.length() >= 10 ? r.publishedAt.substring(0, 10) : r.publishedAt;
                org.telegram.ui.Cells.TextCell row = new org.telegram.ui.Cells.TextCell(c);
                row.setTextAndValue("Conuse " + r.label(), date, false);
                row.setBackground(Theme.getSelectorDrawable(true));
                row.setOnClickListener(v -> openUrl(r.htmlUrl));
                rb.addView(row);
            }
        }

        // ---- source ----
        TextView src = Ui.info(c, L.t("Updates come from GitHub Releases: github.com/" + ConuseLinks.GITHUB_REPO,
                "अपडेट GitHub Releases से आते हैं: github.com/" + ConuseLinks.GITHUB_REPO));
        src.setOnClickListener(v -> openUrl("https://github.com/" + ConuseLinks.GITHUB_REPO + "/releases"));
        content.addView(src);
    }

    private void install() {
        Activity a = getParentActivity();
        if (a == null) {
            return;
        }
        if (!UpdateDownload.canInstall(a)) {
            waitingForPermission = true;
            Toast.makeText(a, L.t("First allow “Install unknown apps” for Conuse.", "पहले Conuse के लिए “Install unknown apps” की अनुमति दें।"), Toast.LENGTH_LONG).show();
            UpdateDownload.openInstallPermission(a);
            return;
        }
        UpdateDownload.install(a);
    }

    /** "Update now" (also the badge's one tap): download the APK for this phone and install. */
    void updateNow(Release latest) {
        Context c = getContext();
        if (c == null || latest == null || !Updates.plan().available) {
            return;
        }
        if (UpdateDownload.state == UpdateDownload.State.READY && UpdateDownload.release != null
                && UpdateDownload.release.versionCode == latest.versionCode) {
            install();
            return;
        }
        UpdateDownload.start(c, latest, Updates.variant(), true);
    }

    private LinearLayout variantRow(Context c, Variant auto) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(17), dp(6), dp(17), dp(10));
        Variant choice = Updates.variantChoice();
        row.addView(chip(c, L.t("Auto", "ऑटो"), choice == null, true, () -> Updates.setVariantChoice(null)),
                LayoutHelper.createLinear(0, 34, 1f, 3, 0, 3, 0));
        for (Variant v : Variant.values()) {
            boolean can = v.canRun(Build.SUPPORTED_ABIS);
            row.addView(chip(c, v.label, choice == v, can, () -> {
                if (can) {
                    Updates.setVariantChoice(v);
                } else {
                    Toast.makeText(c, L.t("This phone cannot run " + v.label + " (it needs 32-bit ARM).",
                            "यह फ़ोन " + v.label + " नहीं चला सकता (इसके लिए 32-bit ARM चाहिए)।"), Toast.LENGTH_LONG).show();
                }
            }), LayoutHelper.createLinear(0, 34, 1f, 3, 0, 3, 0));
        }
        return row;
    }

    private static TextView chip(Context c, String text, boolean selected, boolean enabled, Runnable click) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        t.setTypeface(selected ? AndroidUtilities.bold() : null);
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(17));
        if (selected) {
            bg.setColor(accent);
            t.setTextColor(com.conuse.ui.AppTabs.onColor(accent));
        } else {
            bg.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText), 0.06f));
            t.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        }
        t.setBackground(bg);
        t.setAlpha(enabled ? 1f : 0.4f);
        t.setOnClickListener(v -> click.run());
        return t;
    }

    private static String phoneLine() {
        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?";
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        try {
            ((android.app.ActivityManager) org.telegram.messenger.ApplicationLoader.applicationContext
                    .getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        } catch (Exception ignore) {
        }
        String ram = mi.totalMem > 0 ? String.format(java.util.Locale.US, "%.1f GB RAM", mi.totalMem / 1073741824.0) : "";
        return abi + (ram.isEmpty() ? "" : ", " + ram);
    }

    private void openUrl(String url) {
        if (url == null || url.isEmpty() || getParentActivity() == null) {
            return;
        }
        if (!com.conuse.browser.ui.BrowserHostActivity.openFromTelegram(getParentActivity(), Uri.parse(url))) {
            try {
                getParentActivity().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignore) {
            }
        }
    }

    /** A thin rounded progress bar. */
    static final class ProgressBar extends View {
        private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint front = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float value;

        ProgressBar(Context c) {
            super(c);
            front.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
            back.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText), 0.08f));
        }

        void set(float v) {
            value = Math.max(0, Math.min(1, v));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float rad = getHeight() / 2f;
            r.set(0, 0, getWidth(), getHeight());
            canvas.drawRoundRect(r, rad, rad, back);
            r.set(0, 0, Math.max(getHeight(), getWidth() * value), getHeight());
            canvas.drawRoundRect(r, rad, rad, front);
        }
    }
}

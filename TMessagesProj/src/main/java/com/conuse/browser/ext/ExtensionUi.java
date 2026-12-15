/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ext;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.engine.gecko.GeckoEngine;
import com.conuse.browser.engine.gecko.GeckoHost;

import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebExtension;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The browser side of web extensions: the install permission prompt, toolbar actions (buttons in
 * the menu, with badge, that open the extension's popup), tabs that extensions open (dashboards,
 * options pages) and the "open options" request. Keeps the latest action of every extension.
 */
public final class ExtensionUi {

    /** Implemented by the browser screen so extensions can open tabs. */
    public interface TabHost {
        Activity activity();

        /** Adds a tab around an engine whose session Gecko opens itself. */
        void adoptTab(BrowserEngine engine);

        /** Opens a URL in a new normal tab. */
        void openUrlInNewTab(String url);
    }

    private static TabHost host;
    private static final Map<String, WebExtension> extensions = new LinkedHashMap<>();
    private static final Map<String, WebExtension.Action> actions = new LinkedHashMap<>();
    private static final Map<String, WebExtension.ActionDelegate> actionDelegates = new LinkedHashMap<>();
    private static boolean started;

    private ExtensionUi() {
    }

    public static void attach(TabHost h) {
        host = h;
        if (!BrowserEngine.EngineFactory.usesGecko()) {
            return;
        }
        GeckoHost gh = GeckoHost.get();
        gh.setInstallPrompt(ExtensionUi::askInstall);
        if (!started) {
            started = true;
            refresh();
        }
    }

    /** Re-reads the installed extensions and hooks their delegates. */
    public static void refresh() {
        GeckoHost.get().extensions().list().accept(list -> {
            if (list == null) return;
            extensions.clear();
            for (WebExtension e : list) {
                register(e);
            }
        });
    }

    public static void register(WebExtension e) {
        if (e == null || GeckoHost.HELPER_ID.equals(e.id)) {
            return;
        }
        extensions.put(e.id, e);
        WebExtension.ActionDelegate ad = new WebExtension.ActionDelegate() {
            @Override
            public void onBrowserAction(WebExtension ext, GeckoSession session, WebExtension.Action action) {
                if (session == null) {
                    actions.put(ext.id, action);
                } else {
                    WebExtension.Action def = actions.get(ext.id);
                    actions.put(ext.id, def == null ? action : action.withDefault(def));
                }
            }

            @Override
            public void onPageAction(WebExtension ext, GeckoSession session, WebExtension.Action action) {
                onBrowserAction(ext, session, action);
            }

            @Override
            public GeckoResult<GeckoSession> onTogglePopup(WebExtension ext, WebExtension.Action action) {
                return showPopup(ext);
            }

            @Override
            public GeckoResult<GeckoSession> onOpenPopup(WebExtension ext, WebExtension.Action action) {
                return showPopup(ext);
            }
        };
        e.setActionDelegate(ad);
        actionDelegates.put(e.id, ad);
        e.setTabDelegate(new WebExtension.TabDelegate() {
            @Override
            public GeckoResult<GeckoSession> onNewTab(WebExtension ext, WebExtension.CreateTabDetails details) {
                TabHost h = host;
                if (h == null || h.activity() == null) {
                    return GeckoResult.fromValue(null);
                }
                GeckoEngine engine = new GeckoEngine(h.activity(), BrowserEngine.TabOptions.normal(), false);
                h.adoptTab(engine);
                return GeckoResult.fromValue(engine.session());
            }

            @Override
            public void onOpenOptionsPage(WebExtension ext) {
                openOptions(ext);
            }
        });
    }

    /** Lets a tab's per-page action updates (badge counts) reach us; called when a Gecko tab becomes visible. */
    public static void bindSession(GeckoSession session) {
        for (Map.Entry<String, WebExtension.ActionDelegate> en : actionDelegates.entrySet()) {
            WebExtension e = extensions.get(en.getKey());
            if (e != null) {
                try {
                    session.getWebExtensionController().setActionDelegate(e, en.getValue());
                } catch (Exception ignore) {
                }
            }
        }
    }

    public static void forget(String id) {
        actionDelegates.remove(id);
        extensions.remove(id);
        actions.remove(id);
    }

    public static void openOptions(WebExtension ext) {
        String url = ext.metaData.optionsPageUrl;
        TabHost h = host;
        if (TextUtils.isEmpty(url)) {
            if (h != null && h.activity() != null) {
                Toast.makeText(h.activity(), "This extension has no settings page", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (h != null) {
            h.openUrlInNewTab(url);
        } else {
            com.conuse.browser.ui.BrowserHostActivity.open(org.telegram.messenger.ApplicationLoader.applicationContext, url);
        }
    }

    // ---- popups ----

    private static GeckoResult<GeckoSession> showPopup(WebExtension ext) {
        TabHost h = host;
        Activity a = h == null ? null : h.activity();
        if (a == null || a.isFinishing()) {
            return GeckoResult.fromValue(null);
        }
        GeckoSession session = new GeckoSession();
        Dialog d = new Dialog(a, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        bg.setColor(Theme.getColor(Theme.key_dialogBackground));
        root.setBackground(bg);
        TextView title = new TextView(a);
        title.setText(ext.metaData.name);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        title.setPadding(dp(18), dp(14), dp(18), dp(8));
        root.addView(title);
        GeckoView view = new GeckoView(a);
        root.addView(view, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 460));
        d.setContentView(root);
        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override
            public void onCloseRequest(GeckoSession s) {
                d.dismiss();
            }
        });
        d.setOnDismissListener(x -> {
            try {
                view.releaseSession();
            } catch (Exception ignore) {
            }
            session.close();
        });
        Window w = d.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
        d.show();
        // the popup page is loaded by Gecko into this (already open) session
        session.open(GeckoHost.get().runtime());
        view.setSession(session);
        return GeckoResult.fromValue(session);
    }

    /** Opens an extension's toolbar popup for the given tab (e.g. uBlock Origin's panel from the shield). */
    public static void openActionPopup(Activity a, String extensionId, BrowserEngine tab) {
        WebExtension.Action action = actions.get(extensionId);
        if (action == null) {
            WebExtension e = extensions.get(extensionId);
            Toast.makeText(a, e == null ? "uBlock Origin is not installed. Add it in Extensions." : "The extension isn't ready yet", Toast.LENGTH_SHORT).show();
            return;
        }
        action.click();
    }

    /** Adds one button per extension toolbar action to the browser menu. */
    public static void addActionButtons(Activity a, LinearLayout parent, BrowserEngine tab, Runnable dismiss) {
        if (!BrowserEngine.EngineFactory.usesGecko() || actions.isEmpty()) {
            return;
        }
        TextView header = new TextView(a);
        header.setText("Extensions");
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_dialogTextBlue2));
        header.setPadding(dp(18), dp(10), dp(18), dp(4));
        parent.addView(header);
        List<String> ids = new ArrayList<>(actions.keySet());
        for (String id : ids) {
            WebExtension.Action action = actions.get(id);
            WebExtension ext = extensions.get(id);
            if (action == null || ext == null || !ext.metaData.enabled || Boolean.FALSE.equals(action.enabled)) continue;
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Theme.getSelectorDrawable(false));
            ImageView icon = new ImageView(a);
            row.addView(icon, LayoutHelper.createLinear(24, 24, 18, 10, 14, 10));
            if (action.icon != null) {
                action.icon.getBitmap(dp(24)).accept(b -> AndroidUtilities.runOnUIThread(() -> {
                    if (b != null) icon.setImageBitmap(b);
                }), e -> {
                });
            }
            TextView name = new TextView(a);
            name.setText(TextUtils.isEmpty(action.title) ? ext.metaData.name : action.title);
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            name.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
            if (!TextUtils.isEmpty(action.badgeText)) {
                TextView badge = new TextView(a);
                badge.setText(action.badgeText);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
                badge.setTextColor(action.badgeTextColor != null ? action.badgeTextColor : 0xffffffff);
                badge.setPadding(dp(6), dp(1), dp(6), dp(1));
                GradientDrawable bb = new GradientDrawable();
                bb.setCornerRadius(dp(8));
                bb.setColor(action.badgeBackgroundColor != null ? action.badgeBackgroundColor : 0xff666666);
                badge.setBackground(bb);
                row.addView(badge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 18, 0));
            }
            row.setOnClickListener(v -> {
                dismiss.run();
                action.click();
            });
            parent.addView(row);
        }
    }

    // ---- install prompt ----

    private static void askInstall(WebExtension extension, String[] permissions, String[] origins, GeckoHost.Answer answer) {
        TabHost h = host;
        Activity a = h == null ? null : h.activity();
        if (a == null || a.isFinishing()) {
            answer.done(false);
            return;
        }
        StringBuilder msg = new StringBuilder();
        msg.append("It will be able to:\n");
        int n = 0;
        if (permissions != null) {
            for (String p : permissions) {
                msg.append("• ").append(Permissions.describe(p)).append('\n');
                n++;
            }
        }
        if (origins != null && origins.length > 0) {
            boolean all = false;
            for (String o : origins) {
                if ("<all_urls>".equals(o) || o.startsWith("*://*/") || o.equals("https://*/*") || o.equals("http://*/*")) all = true;
            }
            msg.append("• ").append(all ? "Read and change your data on all websites" : "Read and change your data on " + origins.length + " site(s)").append('\n');
            n++;
        }
        if (n == 0) msg.setLength(0);
        msg.append("\nOnly add extensions you trust.");
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("Add " + (extension.metaData == null ? "extension" : extension.metaData.name) + "?")
                .setMessage(msg.toString())
                .setPositiveButton("Add", (dialog, w) -> answer.done(true))
                .setNegativeButton("Cancel", (dialog, w) -> answer.done(false))
                .create();
        d.setOnCancelListener(x -> answer.done(false));
        d.show();
    }
}

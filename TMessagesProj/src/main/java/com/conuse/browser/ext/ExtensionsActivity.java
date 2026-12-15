/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ext;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Intent;
import android.net.Uri;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.browser.engine.gecko.GeckoHost;
import com.conuse.browser.ui.BrowserHostActivity;
import com.conuse.browser.ui.ScreenActivity;

import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebExtensionController;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extension Manager: installed extensions with on/off, settings page, permissions, incognito access
 * and remove; add an extension from a .xpi file, from a Firefox Add-ons link, or by browsing
 * addons.mozilla.org. Firefox needs extensions signed by Mozilla, so unsigned files are refused with the reason.
 */
public class ExtensionsActivity extends ScreenActivity {

    private static final int REQ_XPI = 61;
    private static final Pattern AMO_SLUG = Pattern.compile("addons\\.mozilla\\.org/(?:[a-zA-Z-]+/)?(?:firefox|android)/addon/([^/?#]+)");

    @Override
    protected String screenTitle() {
        return "Extensions";
    }

    @Override
    protected void build() {
        if (actions.getChildCount() == 0) {
            addAction(R.drawable.msg_add, this::addMenu);
        }
        LinearLayout list = section("Installed");
        info(list, "Loading…");
        GeckoHost.get().extensions().list().accept(all -> runOnUiThread(() -> {
            list.removeAllViews();
            fill(list, all);
            com.conuse.browser.data.BrowserBackup.rememberExtensions(all);
            fromBackup(all);
        }), e -> runOnUiThread(() -> {
            list.removeAllViews();
            info(list, "Couldn't read extensions: " + e);
        }));
        info(null, "uBlock Origin comes pre-installed. Unhook and most Firefox extensions for Android can be added with + (Firefox Add-ons or a .xpi file). The YouTube cleaner in Browser settings works without any extension.");
    }

    /** Extensions a restored backup had: Gecko can't install them unseen, so each gets a link to its page. */
    private void fromBackup(List<WebExtension> all) {
        List<com.conuse.browser.data.BrowserBackup.Missing> missing = com.conuse.browser.data.BrowserBackup.missingExtensions(all);
        if (missing.isEmpty()) return;
        LinearLayout box = section("From your backup");
        for (com.conuse.browser.data.BrowserBackup.Missing m : missing) {
            row(box, m.name, "Tap to open its page and add it", R.drawable.msg_download, () -> {
                com.conuse.browser.ui.BrowserHostActivity.open(this, m.url);
                finish();
            }, null);
        }
        row(box, "Hide this list", null, R.drawable.msg_close, () -> {
            com.conuse.browser.data.BrowserBackup.forgetMissing();
            refresh();
        }, null);
    }

    private void fill(LinearLayout list, List<WebExtension> all) {
        int shown = 0;
        if (all != null) {
            for (WebExtension e : all) {
                if (GeckoHost.HELPER_ID.equals(e.id)) continue;
                ExtensionUi.register(e);
                shown++;
                String state = e.metaData.enabled ? "On" : disabledReason(e);
                check(list, e.metaData.name + "  " + e.metaData.version, state, e.metaData.enabled, on -> setEnabled(e, on))
                        .setOnLongClickListener(v -> {
                            details(e);
                            return true;
                        });
                row(list, "Settings, permissions, remove", null, 0, () -> details(e), null);
            }
        }
        if (shown == 0) {
            info(list, "No extensions. Tap + to add one.");
        }
    }

    private static String disabledReason(WebExtension e) {
        int f = e.metaData.disabledFlags;
        if ((f & WebExtension.DisabledFlags.BLOCKLIST) != 0) return "Off: Mozilla blocked it (harmful)";
        if ((f & WebExtension.DisabledFlags.SOFT_BLOCKLIST) != 0) return "Off: Mozilla flagged it";
        if ((f & WebExtension.DisabledFlags.SIGNATURE) != 0) return "Off: not signed by Mozilla";
        if ((f & WebExtension.DisabledFlags.APP_VERSION) != 0) return "Off: doesn't support this Firefox engine version";
        if ((f & WebExtension.DisabledFlags.APP) != 0) return "Off: not supported on Android";
        return "Off";
    }

    private void setEnabled(WebExtension e, boolean on) {
        WebExtensionController c = GeckoHost.get().extensions();
        (on ? c.enable(e, WebExtensionController.EnableSource.USER) : c.disable(e, WebExtensionController.EnableSource.USER))
                .accept(x -> runOnUiThread(this::refresh), err -> runOnUiThread(() -> {
                    Toast.makeText(this, "Couldn't change it: " + err.getMessage(), Toast.LENGTH_LONG).show();
                    refresh();
                }));
    }

    private void details(WebExtension e) {
        WebExtension.MetaData m = e.metaData;
        StringBuilder sb = new StringBuilder();
        if (m.description != null && !m.description.isEmpty()) sb.append(m.description).append("\n\n");
        if (m.creatorName != null) sb.append("By ").append(m.creatorName).append('\n');
        sb.append("Version ").append(m.version).append('\n');
        sb.append(m.allowedInPrivateBrowsing ? "Runs in incognito tabs\n" : "Not in incognito tabs\n");
        sb.append("\nPermissions:\n");
        int n = 0;
        for (String p : m.requiredPermissions) {
            sb.append("• ").append(Permissions.describe(p)).append('\n');
            n++;
        }
        for (String p : m.grantedOptionalPermissions) {
            sb.append("• ").append(Permissions.describe(p)).append(" (optional, granted)\n");
            n++;
        }
        if (m.requiredOrigins.length > 0) {
            sb.append("• Sites: ").append(m.requiredOrigins.length > 3 ? m.requiredOrigins.length + " patterns (incl. " + m.requiredOrigins[0] + ")" : String.join(", ", m.requiredOrigins)).append('\n');
            n++;
        }
        if (n == 0) sb.append("• none\n");
        new AlertDialog.Builder(this)
                .setTitle(m.name)
                .setMessage(sb.toString())
                .setItems(new CharSequence[]{
                        "Open settings page",
                        m.allowedInPrivateBrowsing ? "Don't run in incognito" : "Allow in incognito",
                        "Remove"}, (d, which) -> {
                    if (which == 0) {
                        ExtensionUi.openOptions(e);
                        finish();
                    } else if (which == 1) {
                        GeckoHost.get().extensions().setAllowedInPrivateBrowsing(e, !m.allowedInPrivateBrowsing)
                                .accept(x -> runOnUiThread(this::refresh), err -> {
                                });
                    } else {
                        confirmRemove(e);
                    }
                })
                .show();
    }

    private void confirmRemove(WebExtension e) {
        new AlertDialog.Builder(this)
                .setTitle("Remove " + e.metaData.name + "?")
                .setMessage(GeckoHost.UBLOCK_ID.equals(e.id) ? "Ads will no longer be blocked. You can add uBlock Origin again from Firefox Add-ons." : "Its settings and data are deleted.")
                .setPositiveButton("Remove", (d, w) -> GeckoHost.get().extensions().uninstall(e).accept(x -> runOnUiThread(() -> {
                    ExtensionUi.forget(e.id);
                    refresh();
                }), err -> runOnUiThread(() -> Toast.makeText(this, "Couldn't remove it: " + err.getMessage(), Toast.LENGTH_LONG).show())))
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---- add ----

    private void addMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Add extension")
                .setItems(new CharSequence[]{"Browse Firefox Add-ons", "From a Firefox Add-ons link", "From a .xpi file"}, (d, which) -> {
                    if (which == 0) {
                        BrowserHostActivity.open(this, "https://addons.mozilla.org/android/");
                        finish();
                    } else if (which == 1) {
                        askLink();
                    } else {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                        try {
                            startActivityForResult(Intent.createChooser(i, "Choose .xpi file"), REQ_XPI);
                        } catch (Exception ex) {
                            Toast.makeText(this, "No file picker found", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .show();
    }

    private void askLink() {
        EditText e = new EditText(this);
        e.setHint("https://addons.mozilla.org/…/addon/unhook/");
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(22), dp(4), dp(22), 0);
        box.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Firefox Add-ons link")
                .setMessage("Paste the add-on's page link, or a direct link to a .xpi file.")
                .setView(box)
                .setPositiveButton("Add", (d, w) -> {
                    String url = installUrl(e.getText().toString().trim());
                    if (url == null) {
                        Toast.makeText(this, "That isn't a Firefox Add-ons link", Toast.LENGTH_LONG).show();
                        return;
                    }
                    install(url, WebExtensionController.INSTALLATION_METHOD_MANAGER);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** AMO page → its latest signed file; .xpi links as they are. */
    static String installUrl(String text) {
        Matcher m = AMO_SLUG.matcher(text);
        if (m.find()) {
            return "https://addons.mozilla.org/firefox/downloads/latest/" + m.group(1) + "/latest.xpi";
        }
        if (text.startsWith("https://") && text.toLowerCase(Locale.ROOT).contains(".xpi")) {
            return text;
        }
        return null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_XPI || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        Utilities.globalQueue.postRunnable(() -> {
            File f = new File(getCacheDir(), "install-" + System.currentTimeMillis() + ".xpi");
            try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (Exception ex) {
                FileLog.e(ex);
                runOnUiThread(() -> Toast.makeText(this, "Couldn't read the file", Toast.LENGTH_SHORT).show());
                return;
            }
            runOnUiThread(() -> install("file://" + f.getAbsolutePath(), WebExtensionController.INSTALLATION_METHOD_FROM_FILE));
        });
    }

    private void install(String url, String method) {
        Toast.makeText(this, "Installing…", Toast.LENGTH_SHORT).show();
        ExtensionUi.attach(new ExtensionUi.TabHost() {
            @Override
            public android.app.Activity activity() {
                return ExtensionsActivity.this;
            }

            @Override
            public void adoptTab(com.conuse.browser.engine.BrowserEngine engine) {
            }

            @Override
            public void openUrlInNewTab(String u) {
                BrowserHostActivity.open(ExtensionsActivity.this, u);
            }
        });
        GeckoHost.get().extensions().install(url, method).accept(ext -> runOnUiThread(() -> {
            if (url.startsWith("file://")) new File(url.substring(7)).delete();
            if (ext != null) {
                ExtensionUi.register(ext);
                Toast.makeText(this, ext.metaData.name + " added", Toast.LENGTH_SHORT).show();
            }
            refresh();
        }), err -> runOnUiThread(() -> {
            if (url.startsWith("file://")) new File(url.substring(7)).delete();
            new AlertDialog.Builder(this)
                    .setTitle("Couldn't add the extension")
                    .setMessage(installError(err))
                    .setPositiveButton("OK", null)
                    .show();
        }));
    }

    /** Why an install failed, in plain words. */
    static String installError(Throwable err) {
        if (err instanceof WebExtension.InstallException) {
            switch (((WebExtension.InstallException) err).code) {
                case WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED:
                    return "Cancelled.";
                case WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE:
                    return "Download failed. Check your connection.";
                case WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED:
                    return "The extension isn't signed by Mozilla. Firefox (and Conuse) only run signed extensions from addons.mozilla.org.";
                case WebExtension.InstallException.ErrorCodes.ERROR_CORRUPT_FILE:
                case WebExtension.InstallException.ErrorCodes.ERROR_INCORRECT_HASH:
                    return "The file is damaged or isn't a Firefox extension.";
                case WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE:
                case WebExtension.InstallException.ErrorCodes.ERROR_UNEXPECTED_ADDON_VERSION:
                    return "This extension doesn't support Firefox for Android or this engine version.";
                case WebExtension.InstallException.ErrorCodes.ERROR_UNSUPPORTED_ADDON_TYPE:
                case WebExtension.InstallException.ErrorCodes.ERROR_UNEXPECTED_ADDON_TYPE:
                    return "This is a theme, dictionary or language pack, not an extension. Only extensions are supported.";
                case WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED:
                case WebExtension.InstallException.ErrorCodes.ERROR_SOFT_BLOCKED:
                    return "Mozilla has blocked this extension (harmful or broken).";
                case WebExtension.InstallException.ErrorCodes.ERROR_FILE_ACCESS:
                    return "The file couldn't be read.";
                default:
                    return "Error " + ((WebExtension.InstallException) err).code + ".";
            }
        }
        return err == null ? "Unknown error." : String.valueOf(err.getMessage());
    }
}

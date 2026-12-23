/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.role.RoleManager;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.browser.AdBlocker;
import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.data.Passwords;
import com.conuse.browser.data.Profiles;
import com.conuse.browser.engine.BrowserEngine;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.text.DateFormat;
import java.util.Date;

/** Settings → Browser: every browser switch in one place. */
public class BrowserPrefsActivity extends ScreenActivity {

    @Override
    protected String screenTitle() {
        return "Browser settings";
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void applyGecko() {
        if (BrowserEngine.EngineFactory.usesGecko() && com.conuse.browser.engine.gecko.GeckoHost.isStarted()) {
            com.conuse.browser.engine.gecko.GeckoHost.get().applyPrefs();
        }
    }

    @Override
    protected void build() {
        boolean gecko = BrowserEngine.EngineFactory.usesGecko();

        LinearLayout general = section("General");
        row(general, "Open browser", null, R.drawable.msg_language, () -> BrowserHostActivity.open(this, null), null);
        row(general, "Set as default browser", isDefault() ? "Conuse is your default browser" : "Open every link from any app in Conuse", R.drawable.msg_openin, this::setDefault, null);
        check(general, "Address bar at the top", "Off = at the bottom", BrowserStore.addressBarTop(), BrowserStore::setAddressBarTop);
        check(general, "Restore previous session", "Off = every start opens a fresh new tab", BrowserStore.restoreSession(), BrowserStore::setRestoreSession);
        row(general, "Search engine", BrowserStore.searchEngine() == UrlInput.Engine.CUSTOM ? BrowserStore.customSearch() : BrowserStore.searchEngine().title, R.drawable.msg_search, this::pickEngine, null);
        check(general, "Search suggestions", "Suggestions from your search engine while typing (never in incognito)", BrowserStore.searchSuggestions(), BrowserStore::setSearchSuggestions);
        row(general, "Profiles", "Current: " + Profiles.currentName(), R.drawable.msg_contacts, () -> ProfilesDialog.show(this), null);
        row(general, "History", null, R.drawable.msg_recent, () -> startActivity(new Intent(this, HistoryActivity.class)), null);
        row(general, "Bookmarks", null, R.drawable.conuse_ic_bookmark, () -> startActivity(new Intent(this, BookmarksActivity.class)), null);

        LinearLayout shield = section("Shield and privacy");
        check(shield, "Shield", "Block trackers, cross-site cookies, cryptominers and fingerprinting on all sites", BrowserStore.shield(), on -> {
            BrowserStore.setShield(on);
            applyGecko();
        });
        check(shield, "Block pop-ups", "Pop-up windows and redirect ads", BrowserStore.blockPopups(), on -> {
            BrowserStore.setBlockPopups(on);
            applyGecko();
        });
        check(shield, "Block website notifications", "Sites can't ask to send notifications. Off = ask for each site", BrowserStore.blockNotifications(), BrowserStore::setBlockNotifications);
        check(shield, "Reject cookie banners", "Answer \"reject\" to cookie pop-ups where Firefox knows the site", BrowserStore.rejectCookieBanners(), on -> {
            BrowserStore.setRejectCookieBanners(on);
            applyGecko();
        });
        check(shield, "Block autoplay with sound", null, BrowserStore.blockAutoplay(), on -> {
            BrowserStore.setBlockAutoplay(on);
            applyGecko();
        });
        row(shield, "Site permissions", "Camera, microphone, location, notifications, desktop sites, shield exceptions", R.drawable.msg_permissions,
                () -> startActivity(new Intent(this, SitePermissionsActivity.class)), null);
        row(shield, "Clear browsing data", "Cache, cookies, history, site data, passwords", R.drawable.msg_clear, () -> ClearDataDialog.show(this), null);

        LinearLayout pw = section("Passwords");
        check(pw, "Save passwords", "Offer to save logins (stored encrypted on this phone, never in backups)", BrowserStore.savePasswords(), on -> {
            BrowserStore.setSavePasswords(on);
            applyGecko();
        });
        row(pw, "Saved passwords", Passwords.count(Profiles.current()) + " saved", R.drawable.msg_secret,
                () -> startActivity(new Intent(this, PasswordsActivity.class)), null);

        LinearLayout ext = section("Extensions and ad blocking");
        if (gecko) {
            row(ext, "Extensions", "uBlock Origin, add Firefox extensions, settings, permissions", R.drawable.conuse_ic_extension,
                    () -> startActivity(new Intent(this, com.conuse.browser.ext.ExtensionsActivity.class)), null);
        } else {
            AdBlocker ab = AdBlocker.get();
            check(ext, "Block ads (built-in lists)", null, BrowserStore.adBlock(), BrowserStore::setAdBlock);
            check(ext, "Update filter lists weekly", null, BrowserStore.autoUpdateLists(), BrowserStore::setAutoUpdateLists);
            long last = ab.lastUpdate();
            row(ext, "Update filter lists now", last == 0 ? "Never updated" : "Last: " + DateFormat.getDateInstance().format(new Date(last))
                    + " · " + ab.networkRules() + " blocking / " + ab.cosmeticRules() + " hiding rules", R.drawable.msg_retry, () -> {
                Toast.makeText(this, "Updating…", Toast.LENGTH_SHORT).show();
                ab.update(error -> runOnUiThread(() -> {
                    Toast.makeText(this, error == null ? "Filter lists updated" : error, Toast.LENGTH_LONG).show();
                    refresh();
                }));
            }, null);
        }

        LinearLayout video = section("Video and focus time");
        check(video, "Background play", "Keep audio playing when the screen is off or you use another app", BrowserStore.backgroundPlay(), BrowserStore::setBackgroundPlay);
        check(video, "Popup when leaving full screen", "Going home from a full-screen video keeps it in a small window", BrowserStore.autoPopup(), BrowserStore::setAutoPopup);
        int limit = BrowserStore.focusLimitMinutes();
        row(video, "Daily focus limit", (limit == 0 ? "Off" : limit + " minutes a day") + " · used today: "
                + com.conuse.browser.media.MediaCenter.get().usedMinutesToday() + " min", R.drawable.msg_recent, this::pickFocusLimit, null);

        // update Phase 11: quiet tabs and tab sleeping
        LinearLayout quiet = section("Quiet tabs");
        check(quiet, "Save data with quiet tabs", "Tabs you are not looking at are paused; in the Telegram section the whole browser is quiet",
                BrowserStore.quietTabs(), on -> {
                    BrowserStore.setQuietTabs(on);
                    QuietTabs.apply();
                    applyGecko();
                    refresh();
                });
        info(quiet, "Paused tabs stop timers, auto-refresh and background loading, so they use almost no mobile data. When you leave Conuse, other tabs are unloaded after 1 minute and the open tab after 10 minutes; they come back when you open them. Tabs playing sound, uploads, payments, half-filled forms and downloads are never cut off. Off: every tab keeps running like before.");
        if (BrowserStore.quietTabs()) {
            row(quiet, "Put idle tabs to sleep after", sleepLabel(BrowserStore.sleepAfterMinutes()), R.drawable.msg_recent, this::pickSleepTime, null);
            info(quiet, "A sleeping tab frees memory and data. It stays in the tab list (dimmed, with \"zzz\") and loads again when you open it, back to where you were where possible.");
            java.util.TreeSet<String> sites = BrowserStore.neverSleepSites();
            row(quiet, "Sites that never sleep", sites.isEmpty() ? "None. Add chat, live-score or mail sites here" : String.join(", ", sites),
                    R.drawable.msg_mute, this::editNeverSleep, null);
            info(quiet, "Chat, live-score and mail sites show new things late while paused or asleep. Put them on this list to keep them always running. You can also use \"Never sleep this site\" in the ⋮ menu.");
        }

        LinearLayout dl = section("Downloads");
        row(dl, "Downloads", "Running, paused and finished downloads", R.drawable.msg_download,
                () -> startActivity(new Intent(this, DownloadsActivity.class)), null);
        int conns = BrowserStore.downloadConnections();
        row(dl, "Connections per download", conns + (conns == 1 ? " (one at a time)" : " at once, where the server allows it"), R.drawable.msg_download_settings, this::pickConnections, null);
        info(dl, "Files are saved in a \"Conuse\" folder: pictures and videos show in your gallery. App files (APK) always ask first. Download only what you are allowed to; you are responsible for copyright.");

        LinearLayout backup = section("Backup");
        row(backup, "Back up or restore", "Bookmarks, favourites, settings, search engine, profiles, site switches and your extension list", R.drawable.msg_archive,
                this::openBackup, null);
        info(backup, "Part of Conuse's one backup file. Passwords, history and cookies are never in it. Extensions are listed by name; after a restore, Extensions shows links to add them again.");

        LinearLayout yt = section("YouTube");
        row(yt, "YouTube and short videos", "Shorts and Reels, distractions, ad blocking", R.drawable.msg_videocall,
                () -> startActivity(new Intent(this, YouTubeActivity.class)), null);

        LinearLayout engine = section("Engine");
        info(engine, "Pages are shown by " + BrowserEngine.EngineFactory.name() + "."
                + (Build.VERSION.SDK_INT < BrowserEngine.EngineFactory.GECKO_MIN_SDK ? " The Firefox engine needs Android 8 or newer." : ""));
        if (gecko) {
            check(engine, "Site isolation", "Every site in its own process: more protection from harmful sites, but uses much more memory. Restart Conuse after changing",
                    BrowserStore.siteIsolation(), BrowserStore::setSiteIsolation);
        }
        if (Build.VERSION.SDK_INT >= BrowserEngine.EngineFactory.GECKO_MIN_SDK) {
            check(engine, "Use Android WebView instead", "Only if a site doesn't work. No extensions in WebView. Restart the browser after changing", BrowserStore.forceWebView(), BrowserStore::setForceWebView);
        }
    }

    private void pickConnections() {
        CharSequence[] names = {"1", "2", "4", "6 (recommended)", "8"};
        int[] values = {1, 2, 4, 6, 8};
        new AlertDialog.Builder(this)
                .setTitle("Connections per download")
                .setItems(names, (d, which) -> {
                    BrowserStore.setDownloadConnections(values[which]);
                    refresh();
                })
                .show();
    }

    private static String sleepLabel(int m) {
        if (m <= 0) return "Never while Conuse is open";
        return m % 60 == 0 ? (m / 60) + (m == 60 ? " hour" : " hours") + " without use" : m + " minutes without use";
    }

    private void pickSleepTime() {
        int[] values = {0, 5, 15, 30, 60, 180};
        new AlertDialog.Builder(this)
                .setTitle("Put idle tabs to sleep after")
                .setItems(new CharSequence[]{"Never while Conuse is open", "5 minutes", "15 minutes", "30 minutes", "1 hour", "3 hours", "Custom…"}, (d, which) -> {
                    if (which < values.length) {
                        BrowserStore.setSleepAfterMinutes(values[which]);
                        refresh();
                    } else {
                        VideoSheet.askMinutes(this, "Minutes without use", m -> {
                            BrowserStore.setSleepAfterMinutes(m);
                            refresh();
                        });
                    }
                })
                .show();
    }

    /** The never-sleep list: tap a site to remove it, or add one. */
    private void editNeverSleep() {
        java.util.List<String> sites = new java.util.ArrayList<>(BrowserStore.neverSleepSites());
        CharSequence[] items = new CharSequence[sites.size() + 1];
        items[0] = "+ Add a site";
        for (int i = 0; i < sites.size(); i++) {
            items[i + 1] = sites.get(i) + "   (tap to remove)";
        }
        new AlertDialog.Builder(this)
                .setTitle("Sites that never sleep")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        android.widget.EditText edit = new android.widget.EditText(this);
                        edit.setHint("example.com");
                        edit.setSingleLine(true);
                        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
                        box.setPadding(org.telegram.messenger.AndroidUtilities.dp(22), 0, org.telegram.messenger.AndroidUtilities.dp(22), 0);
                        box.addView(edit);
                        new AlertDialog.Builder(this)
                                .setTitle("Add a site")
                                .setView(box)
                                .setPositiveButton("Add", (d2, w2) -> {
                                    BrowserStore.setNeverSleep(edit.getText().toString(), true);
                                    QuietTabs.apply();
                                    refresh();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    } else {
                        BrowserStore.setNeverSleep(sites.get(which - 1), false);
                        QuietTabs.apply();
                        refresh();
                    }
                })
                .show();
    }

    private void openBackup() {
        Intent i = new Intent(this, org.telegram.ui.LaunchActivity.class);
        i.setAction("com.conuse.OPEN_BACKUP");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    private void pickFocusLimit() {
        int[] values = {0, 15, 30, 60, 120};
        new AlertDialog.Builder(this)
                .setTitle("Daily focus limit")
                .setItems(new CharSequence[]{"Off", "15 minutes", "30 minutes", "1 hour", "2 hours", "Custom…"}, (d, which) -> {
                    if (which < values.length) {
                        BrowserStore.setFocusLimitMinutes(values[which]);
                        refresh();
                    } else {
                        VideoSheet.askMinutes(this, "Minutes per day", m -> {
                            BrowserStore.setFocusLimitMinutes(m);
                            refresh();
                        });
                    }
                })
                .show();
    }

    // ---- default browser ----

    private boolean isDefault() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = getSystemService(RoleManager.class);
            return rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && rm.isRoleHeld(RoleManager.ROLE_BROWSER);
        }
        Intent probe = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"));
        android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(probe, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    private void setDefault() {
        if (isDefault()) {
            Toast.makeText(this, "Conuse is already your default browser", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                try {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 71);
                    return;
                } catch (Exception ignore) {
                }
            }
        }
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "Open Android Settings → Apps → Default apps → Browser app, and choose Conuse", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        refresh();
    }

    // ---- search engine ----

    private void pickEngine() {
        UrlInput.Engine[] all = UrlInput.Engine.values();
        CharSequence[] names = new CharSequence[all.length];
        for (int i = 0; i < all.length; i++) {
            names[i] = all[i] == UrlInput.Engine.CUSTOM ? "Custom URL…" : all[i].title;
        }
        new AlertDialog.Builder(this)
                .setTitle("Search engine")
                .setItems(names, (d, which) -> {
                    if (all[which] == UrlInput.Engine.CUSTOM) {
                        customEngine();
                    } else {
                        BrowserStore.setSearchEngine(all[which]);
                        refresh();
                    }
                })
                .show();
    }

    private void customEngine() {
        EditText e = new EditText(this);
        e.setHint("https://example.com/search?q=%s");
        e.setText(BrowserStore.customSearch());
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(22), dp(4), dp(22), 0);
        box.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Custom search URL")
                .setMessage("Put %s where the search words go.")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String t = e.getText().toString().trim();
                    if (!t.startsWith("http") || !t.contains("%s")) {
                        Toast.makeText(this, "The URL must start with http and contain %s", Toast.LENGTH_LONG).show();
                        return;
                    }
                    BrowserStore.setCustomSearch(t);
                    BrowserStore.setSearchEngine(UrlInput.Engine.CUSTOM);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

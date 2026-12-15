/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.widget.LinearLayout;

import com.conuse.browser.core.UrlInput;
import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.data.Profiles;
import com.conuse.browser.engine.BrowserEngine;

import org.mozilla.geckoview.GeckoSession.PermissionDelegate;
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission;
import org.telegram.ui.ActionBar.AlertDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Every site's permissions in one list (camera, microphone, location, notifications, autoplay,
 * DRM, ...), plus desktop-site and shield exceptions. Tap an entry to allow, block or forget it.
 */
public class SitePermissionsActivity extends ScreenActivity {

    @Override
    protected String screenTitle() {
        return "Site permissions";
    }

    @Override
    protected void build() {
        String profile = Profiles.current();
        LinearLayout perms = section("Permissions");
        if (BrowserEngine.EngineFactory.usesGecko()) {
            info(perms, "Loading…");
            com.conuse.browser.engine.gecko.GeckoHost.get().runtime().getStorageController().getAllPermissions().accept(all -> runOnUiThread(() -> {
                perms.removeAllViews();
                fillPermissions(perms, all);
            }), e -> runOnUiThread(() -> {
                perms.removeAllViews();
                info(perms, "Couldn't read permissions.");
            }));
        } else {
            info(perms, "Site permissions are managed by Android WebView here.");
        }

        LinearLayout desktop = section("Desktop site");
        List<String> d = BrowserDb.get().sitesWith(profile, "desktop");
        if (d.isEmpty()) info(desktop, "No sites. Use \"Desktop site\" in the menu; Conuse remembers it per site.");
        for (String host : d) {
            row(desktop, host, "Always desktop · tap to remove", 0, () -> {
                BrowserDb.get().setSiteFlag(profile, host, "desktop", false);
                refresh();
            }, null);
        }

        LinearLayout shield = section("Shield off (exceptions)");
        List<String> s = BrowserDb.get().sitesWith(profile, "shield_off");
        if (s.isEmpty()) info(shield, "No exceptions. Use the shield button next to the address bar.");
        for (String host : s) {
            row(shield, host, "Shield off · tap to turn it back on", 0, () -> {
                BrowserDb.get().setSiteFlag(profile, host, "shield_off", false);
                refresh();
            }, null);
        }
    }

    private static String name(int p) {
        switch (p) {
            case PermissionDelegate.PERMISSION_GEOLOCATION:
                return "Location";
            case PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION:
                return "Notifications";
            case PermissionDelegate.PERMISSION_PERSISTENT_STORAGE:
                return "Permanent storage";
            case PermissionDelegate.PERMISSION_XR:
                return "Virtual reality";
            case PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE:
                return "Autoplay with sound";
            case PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE:
                return "Autoplay muted";
            case PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS:
                return "Protected content (DRM)";
            case PermissionDelegate.PERMISSION_TRACKING:
                return "Tracking protection exception";
            case PermissionDelegate.PERMISSION_STORAGE_ACCESS:
                return "Cross-site cookies";
            case PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS:
            case PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS:
                return "Local network";
            default:
                return "Permission " + p;
        }
    }

    private void fillPermissions(LinearLayout box, List<ContentPermission> all) {
        Map<String, List<ContentPermission>> bySite = new TreeMap<>();
        for (ContentPermission p : all) {
            if (p.privateMode || p.value == ContentPermission.VALUE_PROMPT) continue;
            String host = UrlInput.host(p.uri);
            if (host.isEmpty()) host = p.uri;
            List<ContentPermission> l = bySite.get(host);
            if (l == null) bySite.put(host, l = new ArrayList<>());
            l.add(p);
        }
        if (bySite.isEmpty()) {
            info(box, "No site has asked for a permission yet.");
            return;
        }
        for (Map.Entry<String, List<ContentPermission>> e : bySite.entrySet()) {
            StringBuilder sub = new StringBuilder();
            for (ContentPermission p : e.getValue()) {
                if (sub.length() > 0) sub.append(" · ");
                sub.append(name(p.permission)).append(p.value == ContentPermission.VALUE_ALLOW ? ": allowed" : ": blocked");
            }
            row(box, e.getKey(), sub.toString(), 0, () -> editSite(e.getKey(), e.getValue()), null);
        }
    }

    private void editSite(String host, List<ContentPermission> perms) {
        CharSequence[] items = new CharSequence[perms.size() + 1];
        for (int i = 0; i < perms.size(); i++) {
            ContentPermission p = perms.get(i);
            items[i] = name(p.permission) + " — " + (p.value == ContentPermission.VALUE_ALLOW ? "allowed" : "blocked");
        }
        items[perms.size()] = "Forget all for this site";
        new AlertDialog.Builder(this)
                .setTitle(host)
                .setItems(items, (d, which) -> {
                    org.mozilla.geckoview.StorageController sc = com.conuse.browser.engine.gecko.GeckoHost.get().runtime().getStorageController();
                    if (which == perms.size()) {
                        for (ContentPermission p : perms) sc.setPermission(p, ContentPermission.VALUE_PROMPT);
                        refresh();
                        return;
                    }
                    ContentPermission p = perms.get(which);
                    new AlertDialog.Builder(this)
                            .setTitle(name(p.permission))
                            .setItems(new CharSequence[]{"Allow", "Block", "Ask again next time"}, (d2, w2) -> {
                                sc.setPermission(p, w2 == 0 ? ContentPermission.VALUE_ALLOW : w2 == 1 ? ContentPermission.VALUE_DENY : ContentPermission.VALUE_PROMPT);
                                refresh();
                            })
                            .show();
                })
                .show();
    }
}

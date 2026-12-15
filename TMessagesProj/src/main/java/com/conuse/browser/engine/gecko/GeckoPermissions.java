/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine.gecko;

import android.app.Activity;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.engine.EngineUi;

import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.PermissionDelegate;
import org.telegram.ui.ActionBar.AlertDialog;

/**
 * Website permissions. Camera, microphone, location, notifications, DRM, local network and
 * cross-site storage are asked once per site and remembered in Gecko's permission store (edited in
 * Browser → Site permissions). Website notifications are refused without asking while "Block
 * website notifications" is on; autoplay follows the autoplay setting. Incognito answers are not kept.
 */
final class GeckoPermissions implements PermissionDelegate {

    private final GeckoPrompts.UiSource ui;
    private final BrowserEngine.TabOptions options;

    GeckoPermissions(GeckoPrompts.UiSource ui, BrowserEngine.TabOptions options) {
        this.ui = ui;
        this.options = options;
    }

    static String label(int permission) {
        switch (permission) {
            case PERMISSION_GEOLOCATION:
                return "know your location";
            case PERMISSION_DESKTOP_NOTIFICATION:
                return "show notifications";
            case PERMISSION_PERSISTENT_STORAGE:
                return "store data permanently";
            case PERMISSION_XR:
                return "use virtual reality";
            case PERMISSION_AUTOPLAY_AUDIBLE:
            case PERMISSION_AUTOPLAY_INAUDIBLE:
                return "play media automatically";
            case PERMISSION_MEDIA_KEY_SYSTEM_ACCESS:
                return "play protected (DRM) content";
            case PERMISSION_STORAGE_ACCESS:
                return "use its cookies on this site";
            case PERMISSION_LOCAL_DEVICE_ACCESS:
            case PERMISSION_LOCAL_NETWORK_ACCESS:
                return "access devices on your local network";
            default:
                return "use a feature of your device";
        }
    }

    @Override
    public void onAndroidPermissionsRequest(GeckoSession session, String[] permissions, Callback callback) {
        EngineUi u = ui.get();
        if (u == null || permissions == null || permissions.length == 0) {
            callback.reject();
            return;
        }
        u.requestPermissions(permissions, granted -> {
            if (Boolean.TRUE.equals(granted)) {
                callback.grant();
            } else {
                callback.reject();
            }
        });
    }

    @Override
    public GeckoResult<Integer> onContentPermissionRequest(GeckoSession session, ContentPermission perm) {
        int p = perm.permission;
        if (p == PERMISSION_AUTOPLAY_AUDIBLE) {
            return GeckoResult.fromValue(BrowserStore.blockAutoplay() ? ContentPermission.VALUE_DENY : ContentPermission.VALUE_ALLOW);
        }
        if (p == PERMISSION_AUTOPLAY_INAUDIBLE || p == PERMISSION_PERSISTENT_STORAGE) {
            return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
        }
        if (p == PERMISSION_TRACKING) {
            return GeckoResult.fromValue(ContentPermission.VALUE_PROMPT);
        }
        if (p == PERMISSION_DESKTOP_NOTIFICATION && BrowserStore.blockNotifications()) {
            return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
        }
        Activity a = ui.get() == null ? null : ui.get().activity();
        if (a == null) {
            return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
        }
        GeckoResult<Integer> r = new GeckoResult<>();
        String site = UrlInput.host(perm.uri);
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(site.isEmpty() ? "Website" : site)
                .setMessage("This site wants to " + label(p) + "." + (options.incognito ? "" : " Your answer is remembered for this site."))
                .setPositiveButton("Allow", (dialog, w) -> answer(perm, ContentPermission.VALUE_ALLOW, r))
                .setNegativeButton("Block", (dialog, w) -> answer(perm, ContentPermission.VALUE_DENY, r))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, ContentPermission.VALUE_DENY);
        });
        d.show();
        return r;
    }

    private void answer(ContentPermission perm, int value, GeckoResult<Integer> r) {
        if (!options.incognito) {
            GeckoHost.get().runtime().getStorageController().setPermission(perm, value);
        }
        r.complete(value);
    }

    @Override
    public void onMediaPermissionRequest(GeckoSession session, String uri, MediaSource[] video, MediaSource[] audio, MediaCallback callback) {
        Activity a = ui.get() == null ? null : ui.get().activity();
        if (a == null) {
            callback.reject();
            return;
        }
        MediaSource v = pick(video);
        MediaSource au = pick(audio);
        String what = v != null && au != null ? "your camera and microphone" : v != null ? "your camera" : "your microphone";
        String site = UrlInput.host(uri);
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(site.isEmpty() ? "Website" : site)
                .setMessage("This site wants to use " + what + ".")
                .setPositiveButton("Allow", (dialog, w) -> callback.grant(v, au))
                .setNegativeButton("Block", (dialog, w) -> callback.reject())
                .create();
        d.setOnCancelListener(x -> callback.reject());
        d.show();
    }

    /** Prefers the front camera / the default microphone. */
    private static MediaSource pick(MediaSource[] list) {
        if (list == null || list.length == 0) {
            return null;
        }
        for (MediaSource s : list) {
            if (s.source == MediaSource.SOURCE_CAMERA && s.name != null && s.name.toLowerCase(java.util.Locale.ROOT).contains("front")) {
                return s;
            }
        }
        for (MediaSource s : list) {
            if (s.source == MediaSource.SOURCE_CAMERA || s.source == MediaSource.SOURCE_MICROPHONE) {
                return s;
            }
        }
        return list[0];
    }
}

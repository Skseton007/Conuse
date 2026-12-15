/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine.gecko;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.data.Passwords;
import com.conuse.browser.data.Profiles;

import org.mozilla.geckoview.Autocomplete;
import org.mozilla.geckoview.ContentBlocking;
import org.mozilla.geckoview.GeckoPreferenceController;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebExtensionController;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The one GeckoRuntime of the app (Gecko allows one per process) plus everything shared by all
 * tabs: tracking protection, Gecko prefs, saved logins, built-in extensions (the Conuse helper and the
 * bundled uBlock Origin) and the extension install prompt. Created lazily the first time the browser
 * opens, so Telegram itself never pays for the engine.
 */
public final class GeckoHost {

    public static final String HELPER_ID = "helper@conuse.app";
    public static final String HELPER_URI = "resource://android/assets/conuse/ext/helper/";
    public static final String UBLOCK_ID = "uBlock0@raymondhill.net";
    public static final String UBLOCK_ASSET = "conuse/ext/ublock-origin.xpi";
    public static final String NATIVE_APP = "conuse";

    /** Shown by the UI when an extension asks for permissions during install. */
    public interface InstallPrompt {
        /** Ask the user; call {@code answer} with true to install. */
        void ask(WebExtension extension, String[] permissions, String[] origins, Answer answer);
    }

    public interface Answer {
        void done(boolean allow);
    }

    public interface Ready {
        void onReady(GeckoRuntime runtime);
    }

    private static GeckoHost instance;
    private static final Handler main = new Handler(Looper.getMainLooper());

    private final GeckoRuntime runtime;
    private WebExtension helper;
    private final List<Ready> waitingForHelper = new ArrayList<>();
    private InstallPrompt installPrompt;
    /** id of a bundled extension being installed right now (its prompt is accepted without asking). */
    private volatile String autoAccept;

    public static synchronized GeckoHost get() {
        if (instance == null) {
            instance = new GeckoHost(ApplicationLoader.applicationContext);
        }
        return instance;
    }

    public static boolean isStarted() {
        return instance != null;
    }

    private GeckoHost(Context context) {
        ContentBlocking.Settings blocking = new ContentBlocking.Settings.Builder()
                .antiTracking(ContentBlocking.AntiTracking.DEFAULT | ContentBlocking.AntiTracking.AD
                        | ContentBlocking.AntiTracking.CRYPTOMINING | ContentBlocking.AntiTracking.FINGERPRINTING)
                .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
                .queryParameterStrippingEnabled(true)
                .queryParameterStrippingPrivateBrowsingEnabled(true)
                .build();
        GeckoRuntimeSettings settings = new GeckoRuntimeSettings.Builder()
                .contentBlocking(blocking)
                .preferredColorScheme(Theme.isCurrentThemeDark() ? GeckoRuntimeSettings.COLOR_SCHEME_DARK : GeckoRuntimeSettings.COLOR_SCHEME_LIGHT)
                .loginAutofillEnabled(BrowserStore.savePasswords())
                .aboutConfigEnabled(BuildVars.DEBUG_VERSION)
                .remoteDebuggingEnabled(false)
                .consoleOutput(BuildVars.DEBUG_VERSION)
                .extensionsProcessEnabled(true)
                .extensionsWebAPIEnabled(true)
                // Telegram's widget engine owns the app zygote preload (see AndroidManifest)
                .appZygoteProcessEnabled(false)
                .globalPrivacyControlEnabled(true)
                // one process per site costs 150-300 MB each; by default sites share a few processes
                .fissionEnabled(BrowserStore.siteIsolation())
                .lowMemoryDetection(true)
                .build();
        runtime = GeckoRuntime.create(context, settings);
        runtime.setAutocompleteStorageDelegate(new Logins());
        runtime.setWebNotificationDelegate(new WebNotifications(context));
        applyPrefs();
        setupExtensions();
    }

    public GeckoRuntime runtime() {
        return runtime;
    }

    /** Follows the app's light/dark theme. */
    public void onThemeChanged() {
        runtime.getSettings().setPreferredColorScheme(Theme.isCurrentThemeDark()
                ? GeckoRuntimeSettings.COLOR_SCHEME_DARK : GeckoRuntimeSettings.COLOR_SCHEME_LIGHT);
    }

    public void onConfigurationChanged(Configuration config) {
        runtime.configurationChanged(config);
    }

    /** Settings that Gecko keeps as prefs (cookie banners, pop-ups, autoplay, saved logins). */
    public void applyPrefs() {
        int banners = BrowserStore.rejectCookieBanners() ? 1 : 0; // 1 = reject where a rule exists
        GeckoPreferenceController.setGeckoPref("cookiebanners.service.mode", banners, GeckoPreferenceController.PREF_BRANCH_USER);
        GeckoPreferenceController.setGeckoPref("cookiebanners.service.mode.privateBrowsing", banners, GeckoPreferenceController.PREF_BRANCH_USER);
        GeckoPreferenceController.setGeckoPref("dom.disable_open_during_load", BrowserStore.blockPopups(), GeckoPreferenceController.PREF_BRANCH_USER);
        // 0 allow, 1 block audible, 5 block all
        GeckoPreferenceController.setGeckoPref("media.autoplay.default", BrowserStore.blockAutoplay() ? 1 : 0, GeckoPreferenceController.PREF_BRANCH_USER);
        runtime.getSettings().setLoginAutofillEnabled(BrowserStore.savePasswords());
        // Gecko's camera capture binds its native code to org.webrtc classes, which in this app are
        // Telegram's (calls). Letting Gecko bind them crashes the app, so websites get no camera.
        GeckoPreferenceController.setGeckoPref("media.navigator.video.enabled", false, GeckoPreferenceController.PREF_BRANCH_USER);
        // Same clash for WebRTC connections: the first RTCPeerConnection (many sites make one just to
        // read the IP address) made Gecko bind org.webrtc.JniCommon and the whole app crashed. Off:
        // websites cannot make WebRTC calls; microphone recording still works.
        GeckoPreferenceController.setGeckoPref("media.peerconnection.enabled", false, GeckoPreferenceController.PREF_BRANCH_USER);
        // Quiet tabs (update Phase 11): timers in paused (inactive) tabs run at most once a minute
        // instead of once a second, so polling and auto-refresh nearly stop. Off = Gecko's default.
        GeckoPreferenceController.setGeckoPref("dom.min_background_timeout_value",
                BrowserStore.quietTabs() ? 60000 : 1000, GeckoPreferenceController.PREF_BRANCH_USER);
        // Gecko marks the page process of an inactive (quiet or hidden) tab as low priority, and
        // Android then kills it at once on many phones (Vivo, Xiaomi...): going back to that tab
        // reloaded the whole page. Off = page processes keep the app's priority; quiet tabs still
        // stop timers and painting, and long-idle tabs still sleep (our own QuietTabs).
        GeckoPreferenceController.setGeckoPref("dom.ipc.processPriorityManager.enabled", false, GeckoPreferenceController.PREF_BRANCH_USER);
        if (!BrowserStore.siteIsolation()) {
            // each web content process costs 150-300 MB: two shared ones are enough on a phone
            GeckoPreferenceController.setGeckoPref("dom.ipc.processCount", 2, GeckoPreferenceController.PREF_BRANCH_USER);
        } else {
            GeckoPreferenceController.clearGeckoUserPref("dom.ipc.processCount");
        }
    }

    // ---- extensions ----

    public WebExtensionController extensions() {
        return runtime.getWebExtensionController();
    }

    public void setInstallPrompt(InstallPrompt prompt) {
        installPrompt = prompt;
    }

    /** Runs once the helper extension is ready (immediately if it already is). */
    public void whenHelperReady(Ready ready) {
        if (helper != null) {
            ready.onReady(runtime);
        } else {
            waitingForHelper.add(ready);
        }
    }

    public WebExtension helper() {
        return helper;
    }

    private void setupExtensions() {
        WebExtensionController c = extensions();
        c.setPromptDelegate(new WebExtensionController.PromptDelegate() {
            @Override
            public GeckoResult<WebExtension.PermissionPromptResponse> onInstallPromptRequest(WebExtension extension, String[] permissions, String[] origins, String[] dataCollection) {
                GeckoResult<WebExtension.PermissionPromptResponse> result = new GeckoResult<>();
                if (extension.id.equals(autoAccept)) {
                    result.complete(new WebExtension.PermissionPromptResponse(true, true, false));
                    return result;
                }
                InstallPrompt p = installPrompt;
                if (p == null) {
                    result.complete(new WebExtension.PermissionPromptResponse(false, false, false));
                    return result;
                }
                main.post(() -> p.ask(extension, permissions, origins,
                        allow -> result.complete(new WebExtension.PermissionPromptResponse(allow, allow, false))));
                return result;
            }

            @Override
            public GeckoResult<org.mozilla.geckoview.AllowOrDeny> onUpdatePrompt(WebExtension extension, String[] permissions, String[] origins, String[] dataCollection) {
                return GeckoResult.allow();
            }

            @Override
            public GeckoResult<org.mozilla.geckoview.AllowOrDeny> onOptionalPrompt(WebExtension extension, String[] permissions, String[] origins, String[] dataCollection) {
                GeckoResult<org.mozilla.geckoview.AllowOrDeny> result = new GeckoResult<>();
                InstallPrompt p = installPrompt;
                if (p == null) {
                    return GeckoResult.deny();
                }
                main.post(() -> p.ask(extension, permissions, origins,
                        allow -> result.complete(allow ? org.mozilla.geckoview.AllowOrDeny.ALLOW : org.mozilla.geckoview.AllowOrDeny.DENY)));
                return result;
            }
        });
        c.ensureBuiltIn(HELPER_URI, HELPER_ID).accept(ext -> {
            helper = ext;
            if (ext != null && !ext.metaData.allowedInPrivateBrowsing) {
                c.setAllowedInPrivateBrowsing(ext, true);
            }
            List<Ready> list = new ArrayList<>(waitingForHelper);
            waitingForHelper.clear();
            for (Ready r : list) {
                r.onReady(runtime);
            }
        }, e -> FileLog.e("Conuse helper extension failed: " + e));
        installBundledUBlock();
        // so a backup can name the installed extensions without starting Gecko
        c.list().accept(com.conuse.browser.data.BrowserBackup::rememberExtensions, e -> { });
    }

    /** First run: installs the bundled, Mozilla-signed uBlock Origin. A user who removes it keeps it removed. */
    private void installBundledUBlock() {
        if (BrowserStore.bundledInstalled(UBLOCK_ID)) {
            return;
        }
        extensions().list().accept(list -> {
            if (list != null) {
                for (WebExtension e : list) {
                    if (UBLOCK_ID.equals(e.id)) {
                        BrowserStore.setBundledInstalled(UBLOCK_ID);
                        return;
                    }
                }
            }
            new Thread(() -> {
                File f = new File(ApplicationLoader.applicationContext.getCacheDir(), "ublock-origin.xpi");
                try (InputStream in = ApplicationLoader.applicationContext.getAssets().open(UBLOCK_ASSET);
                     OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                    return;
                }
                main.post(() -> {
                    autoAccept = UBLOCK_ID;
                    extensions().install("file://" + f.getAbsolutePath(), WebExtensionController.INSTALLATION_METHOD_ONBOARDING).accept(ext -> {
                        autoAccept = null;
                        f.delete();
                        if (ext != null) {
                            BrowserStore.setBundledInstalled(UBLOCK_ID);
                            extensions().setAllowedInPrivateBrowsing(ext, true);
                        }
                    }, e -> {
                        autoAccept = null;
                        f.delete();
                        FileLog.e("uBlock Origin install failed: " + e);
                    });
                });
            }, "conuse-ublock").start();
        });
    }

    // ---- saved logins (Gecko asks for them per site; passwords stay encrypted in Passwords) ----

    private static final class Logins implements Autocomplete.StorageDelegate {

        private static Autocomplete.LoginEntry entry(Passwords.Login l) {
            return new Autocomplete.LoginEntry.Builder()
                    .guid(l.guid)
                    .origin(l.origin)
                    .formActionOrigin(l.actionOrigin)
                    .httpRealm(l.realm)
                    .username(l.username)
                    .password(l.password)
                    .build();
        }

        private static String host(String originOrDomain) {
            String s = originOrDomain == null ? "" : originOrDomain;
            return s.contains("://") ? UrlInput.host(s) : s.toLowerCase(java.util.Locale.ROOT);
        }

        @Override
        public GeckoResult<Autocomplete.LoginEntry[]> onLoginFetch(String domain) {
            if (!BrowserStore.savePasswords()) {
                return GeckoResult.fromValue(new Autocomplete.LoginEntry[0]);
            }
            String want = host(domain);
            List<Autocomplete.LoginEntry> out = new ArrayList<>();
            for (Passwords.Login l : Passwords.list(Profiles.current(), null)) {
                if (host(l.origin).equals(want)) {
                    out.add(entry(l));
                }
            }
            return GeckoResult.fromValue(out.toArray(new Autocomplete.LoginEntry[0]));
        }

        @Override
        public GeckoResult<Autocomplete.LoginEntry[]> onLoginFetch() {
            if (!BrowserStore.savePasswords()) {
                return GeckoResult.fromValue(new Autocomplete.LoginEntry[0]);
            }
            List<Autocomplete.LoginEntry> out = new ArrayList<>();
            for (Passwords.Login l : Passwords.list(Profiles.current(), null)) {
                out.add(entry(l));
            }
            return GeckoResult.fromValue(out.toArray(new Autocomplete.LoginEntry[0]));
        }

        @Override
        public void onLoginSave(Autocomplete.LoginEntry login) {
            if (!BrowserStore.savePasswords()) {
                return;
            }
            Passwords.Login l = new Passwords.Login();
            l.guid = login.guid;
            l.origin = login.origin;
            l.actionOrigin = login.formActionOrigin;
            l.realm = login.httpRealm;
            l.username = login.username;
            l.password = login.password;
            Passwords.save(Profiles.current(), l);
        }

        @Override
        public void onLoginUsed(Autocomplete.LoginEntry login, int usedFields) {
            if (login.guid != null) {
                Passwords.markUsed(login.guid);
            }
        }
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine.gecko;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;

import com.conuse.browser.AdBlocker;
import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.data.Profiles;
import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.engine.EngineUi;

import org.json.JSONObject;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.ContentBlocking;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;
import org.telegram.messenger.FileLog;

import java.io.InputStream;
import java.util.List;
import java.util.Set;

/** One browser tab on Firefox's GeckoView engine. */
public final class GeckoEngine implements BrowserEngine {

    private final TabOptions options;
    private GeckoSession session; // Conuse: replaced when a sleeping tab wakes up (update Phase 11)
    private final GeckoView view;
    /** uptimeMillis of the last finger-up on the page: outside apps open only right after a touch. */
    private volatile long lastPageTouch;
    private Listener listener;
    private PageRules rules;
    private EngineUi ui;

    private String url = "about:blank";
    private String title = "";
    private int progress;
    private boolean canBack, canForward, desktop, destroyed;
    private int blocked;
    private GeckoSession.PermissionDelegate.ContentPermission trackingPermission;
    private WebExtension.Port port;
    private boolean fullScreen;
    private final GeckoPrompts prompts;
    private final GeckoPermissions permissions;

    public GeckoEngine(Context context, TabOptions options) {
        this(context, options, true);
    }

    /**
     * @param open false for a tab whose session Gecko itself opens (a tab an extension asked for):
     *             the caller returns {@link #session()} to Gecko and the view is attached once it is open.
     */
    public GeckoEngine(Context context, TabOptions options, boolean open) {
        this.options = options;
        GeckoHost host = GeckoHost.get();
        desktop = options.desktop;
        prompts = new GeckoPrompts(this::engineUi, options.incognito);
        permissions = new GeckoPermissions(this::engineUi, options);
        session = buildSession();
        view = new GeckoView(context) {
            @Override
            public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                    lastPageTouch = android.os.SystemClock.uptimeMillis(); // see onLoadRequest
                }
                return super.dispatchTouchEvent(ev);
            }
        };
        if (open) {
            session.open(host.runtime());
            view.setSession(session);
        }
        attachContext(context);
    }

    /** A new session with this tab's settings and delegates (first start, and waking from sleep). */
    private static final java.util.Map<GeckoSession, GeckoEngine> BY_SESSION = new java.util.WeakHashMap<>();

    /** The tab that owns {@code s} (media notification buttons act on its video). */
    public static GeckoEngine forSession(GeckoSession s) {
        return s == null ? null : BY_SESSION.get(s);
    }

    private GeckoSession buildSession() {
        GeckoHost host = GeckoHost.get();
        GeckoSessionSettings.Builder sb = new GeckoSessionSettings.Builder()
                .usePrivateMode(options.incognito)
                .useTrackingProtection(BrowserStore.shield())
                // keep playing when the tab is in the background or the screen is off (background play)
                .suspendMediaWhenInactive(false);
        String ctx = Profiles.contextId(options.profile);
        if (ctx != null) {
            sb.contextId(ctx);
        }
        applyDesktop(sb, desktop);
        GeckoSession s = new GeckoSession(sb.build());
        BY_SESSION.put(s, this);
        s.setProgressDelegate(new Progress());
        s.setNavigationDelegate(new Navigation());
        s.setContentDelegate(new Content());
        s.setContentBlockingDelegate(new Blocking());
        s.setPromptDelegate(prompts);
        s.setPermissionDelegate(permissions);
        s.setMediaSessionDelegate(com.conuse.browser.media.MediaCenter.get());
        if (!options.incognito) {
            s.setHistoryDelegate(new History());
        }
        host.whenHelperReady(runtime -> {
            if (!destroyed && host.helper() != null) {
                s.getWebExtensionController().setMessageDelegate(host.helper(), new HelperMessages(), GeckoHost.NATIVE_APP);
            }
        });
        return s;
    }

    // ---- quiet tabs and sleeping (update Phase 11) ----

    private GeckoSession.SessionState savedState;
    /** Where the page's video was when it last paused, and where to go on after the tab was frozen. */
    private double videoAt, resumeAt;
    private String videoAtUrl;
    private boolean sleeping, quiet;

    @Override
    public void setQuiet(boolean q) {
        quiet = q;
        if (!sleeping && !destroyed && session.isOpen()) {
            session.setActive(!q);
        }
    }

    @Override
    public boolean isBusy() {
        return videoPlaying || com.conuse.browser.media.AudioOnlyPlayer.activeFor(this)
                || com.conuse.browser.media.MediaCenter.get().isPlayingIn(session);
    }

    @Override
    public boolean isPlayingSound() { // a paused "Audio only" or popup player is silent: its tab may be frozen
        return com.conuse.browser.media.AudioOnlyPlayer.playingFor(this)
                || com.conuse.browser.media.MediaCenter.get().isPlayingIn(session);
    }

    /** elapsedRealtime until which the page must stay loaded (see {@link #holdsWork()}). */
    private long holdUntil;
    private static final long HOLD_FORM_MS = 30 * 60_000L;
    /** A big file on a slow connection takes long; the page can't tell when it is through. */
    private static final long HOLD_UPLOAD_MS = 3 * 3_600_000L;
    private static final java.util.regex.Pattern PAYMENT = java.util.regex.Pattern.compile(
            "razorpay|paytm|phonepe|payu|cashfree|billdesk|ccavenue|instamojo|juspay|easebuzz|stripe|paypal|checkout|/pay(?:ment)?s?(?:[/?.]|$)|netbank|3dsecure|/acs|/otp|upi");

    @Override
    public boolean holdsWork() {
        return android.os.SystemClock.elapsedRealtime() < holdUntil;
    }

    void hold(long ms) {
        holdUntil = Math.max(holdUntil, android.os.SystemClock.elapsedRealtime() + ms);
    }

    /** A file dialog of this page is open, or the page has just got the files. */
    void holdForUpload() {
        hold(HOLD_UPLOAD_MS);
    }

    @Override
    public boolean canSleep() {
        return !sleeping && !destroyed && !isBusy() && !holdsWork() && url != null && url.startsWith("http");
    }

    @Override
    public boolean isSleeping() {
        return sleeping;
    }

    @Override
    public void sleep() {
        if (canSleep()) {
            unload();
        }
    }

    @Override
    public void freeze() {
        if (!sleeping && !destroyed && !isPlayingSound() && !holdsWork() && url != null && url.startsWith("http")) {
            unload();
        }
    }

    @Override
    public void sleepAt(String u) {
        url = u;
        unload();
    }

    /** Closes the page (its memory, timers and connections go away); {@link #wake()} brings it back. */
    private void unload() {
        double own = com.conuse.browser.media.AudioOnlyPlayer.positionFor(this);
        if (own > 0) { // the app's own player had the video: the page goes on from there
            videoAt = own;
            videoAtUrl = url;
        }
        com.conuse.browser.media.AudioOnlyPlayer.onEngineClosed(this);
        resumeAt = videoAt > 5 && url.equals(videoAtUrl) ? videoAt : 0;
        sleeping = true;
        com.conuse.browser.media.MediaCenter.get().onSessionClosed(session);
        try {
            view.releaseSession();
        } catch (Exception ignore) {
        }
        try {
            session.close();
        } catch (Exception ignore) {
        }
        videoPorts.clear();
        videoPort = null;
        port = null;
        hasVideo = videoPlaying = false;
        progress = 100;
    }

    /**
     * Conuse: Android killed (or crashed) the process that held this tab's page. The session is
     * closed now; treat the tab as sleeping so opening it restores the saved state (history,
     * scroll position) instead of leaving a dead page.
     */
    private void onPageProcessLost() {
        if (destroyed || sleeping) {
            return;
        }
        sleeping = true;
        com.conuse.browser.media.MediaCenter.get().onSessionClosed(session);
        try {
            view.releaseSession();
        } catch (Exception ignore) {
        }
        try {
            if (session.isOpen()) {
                session.close();
            }
        } catch (Exception ignore) {
        }
        videoPorts.clear();
        videoPort = null;
        port = null;
        hasVideo = videoPlaying = false;
        progress = 100;
    }

    @Override
    public void wake() {
        if (!sleeping || destroyed) {
            return;
        }
        sleeping = false;
        BY_SESSION.remove(session);
        session = buildSession();
        session.open(GeckoHost.get().runtime());
        view.setSession(session);
        if (savedState != null) {
            session.restoreState(savedState); // history, scroll position and form data
        } else {
            session.loadUri(url);
        }
    }

    private void attachViewIfNeeded() {
        if (view.getSession() == null && session.isOpen()) {
            view.setSession(session);
        }
    }

    private EngineUi engineUi() {
        return ui;
    }

    public GeckoSession session() {
        return session;
    }

    private static void applyDesktop(GeckoSessionSettings.Builder sb, boolean on) {
        sb.userAgentMode(on ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
        sb.viewportMode(on ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
    }

    // ---- BrowserEngine ----

    @Override
    public View view() {
        return view;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setPageRules(PageRules rules) {
        this.rules = rules;
    }

    @Override
    public void setOriginStartScript(String script, Set<String> origins) {
        // Gecko: page scripts go through the helper extension (sent when its content script says hello)
    }

    @Override
    public void loadUrl(String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        wake();
        resumeAt = 0; // another page: nothing to go on with
        String host = UrlInput.host(url);
        if (!host.isEmpty()) {
            boolean siteDesktop = BrowserDb.get().siteFlag(options.profile, host, "desktop");
            if (siteDesktop != desktop) {
                setDesktopInternal(siteDesktop, false);
            }
        }
        this.url = url;
        session.loadUri(url);
    }

    @Override
    public String url() {
        return url;
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public int progress() {
        return progress;
    }

    @Override
    public boolean canGoBack() {
        return canBack;
    }

    @Override
    public void goBack() {
        session.goBack();
    }

    @Override
    public boolean canGoForward() {
        return canForward;
    }

    @Override
    public void goForward() {
        session.goForward();
    }

    @Override
    public void reload() {
        if (sleeping) {
            wake(); // the page process was killed: bring the page back from its saved state
            return;
        }
        session.reload();
    }

    @Override
    public void stop() {
        session.stop();
    }

    @Override
    public void onPause() {
        // stays active so audio/video keep playing in the background; only the focus changes
        session.setFocused(false);
        try {
            GeckoHost.get().extensions().setTabActive(session, false);
        } catch (Exception ignore) {
        }
    }

    @Override
    public void onResume() {
        wake();
        quiet = false;
        session.setActive(true);
        session.setFocused(true);
        try {
            // extensions' popups and tabs API act on the active tab
            GeckoHost.get().extensions().setTabActive(session, true);
        } catch (Exception ignore) {
        }
        com.conuse.browser.ext.ExtensionUi.bindSession(session);
    }

    @Override
    public void attachContext(Context context) {
        if (context instanceof EngineUi) {
            ui = (EngineUi) context;
        }
    }

    @Override
    public void refreshPageRules() {
        sendPageScripts();
        sendVideoSettings();
    }

    @Override
    public void destroy() {
        destroyed = true;
        BY_SESSION.remove(session); // the map's value holds its key: without this a closed tab stayed in memory for ever
        com.conuse.browser.media.AudioOnlyPlayer.onEngineClosed(this);
        com.conuse.browser.media.MediaCenter.get().onSessionClosed(session);
        try {
            view.releaseSession();
        } catch (Exception ignore) {
        }
        try {
            session.close();
        } catch (Exception ignore) {
        }
    }

    @Override
    public String engineName() {
        return "Firefox GeckoView";
    }

    @Override
    public boolean supports(int feature) {
        return true;
    }

    @Override
    public boolean isIncognito() {
        return options.incognito;
    }

    @Override
    public String profile() {
        return options.profile;
    }

    @Override
    public boolean isDesktopMode() {
        return desktop;
    }

    @Override
    public void setDesktopMode(boolean on) {
        String host = UrlInput.host(url);
        boolean youTube = host.equals("youtube.com") || host.endsWith(".youtube.com");
        if (!host.isEmpty() && !options.incognito) {
            BrowserDb.get().setSiteFlag(options.profile, host, "desktop", on);
            if (youTube) {
                // YouTube moves between m. and www. by itself: remember both
                BrowserDb.get().setSiteFlag(options.profile, "m.youtube.com", "desktop", on);
                BrowserDb.get().setSiteFlag(options.profile, "www.youtube.com", "desktop", on);
            }
        }
        if (youTube) {
            // YouTube keeps its own mobile/desktop choice in a cookie and ignores the user agent;
            // app=m|desktop with persist_app=1 changes that choice (a plain reload stayed on desktop)
            setDesktopInternal(on, false);
            android.net.Uri u = android.net.Uri.parse(url);
            android.net.Uri.Builder b = u.buildUpon().authority(on ? "www.youtube.com" : "m.youtube.com").clearQuery();
            for (String k : u.getQueryParameterNames()) {
                if (k.equals("app") || k.equals("persist_app")) continue;
                for (String v : u.getQueryParameters(k)) b.appendQueryParameter(k, v);
            }
            b.appendQueryParameter("app", on ? "desktop" : "m").appendQueryParameter("persist_app", "1");
            this.url = b.build().toString();
            session.loadUri(this.url);
            return;
        }
        setDesktopInternal(on, true);
    }

    private void setDesktopInternal(boolean on, boolean reload) {
        desktop = on;
        GeckoSessionSettings s = session.getSettings();
        s.setUserAgentMode(on ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
        s.setViewportMode(on ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
        if (reload) {
            session.reload();
        }
    }

    @Override
    public void find(String text, boolean backwards, Result<int[]> result) {
        if (text == null || text.isEmpty()) {
            clearFind();
            result.done(new int[]{0, 0});
            return;
        }
        int flags = backwards ? GeckoSession.FINDER_FIND_BACKWARDS : 0;
        session.getFinder().setDisplayFlags(GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL);
        session.getFinder().find(text, flags).accept(r -> {
            if (r == null || !r.found) {
                result.done(new int[]{0, 0});
            } else {
                result.done(new int[]{r.current, r.total});
            }
        }, e -> result.done(new int[]{0, 0}));
    }

    @Override
    public void clearFind() {
        session.getFinder().clear();
    }

    @Override
    public void capture(Result<Bitmap> result) {
        try {
            view.capturePixels().accept(result::done, e -> result.done(null));
        } catch (Exception e) {
            result.done(null);
        }
    }

    @Override
    public void savePdf(Result<InputStream> result) {
        session.saveAsPdf().accept(result::done, e -> {
            FileLog.e(e);
            result.done(null);
        });
    }

    @Override
    public void toggleReader() {
        send("reader", null);
    }

    @Override
    public int blockedCount() {
        return blocked;
    }

    @Override
    public void setShieldForSite(boolean on) {
        String host = UrlInput.host(url);
        if (host.isEmpty()) {
            return;
        }
        if (!options.incognito) {
            BrowserDb.get().setSiteFlag(options.profile, host, "shield_off", !on);
        }
        session.getSettings().setUseTrackingProtection(on && BrowserStore.shield());
        if (trackingPermission != null) {
            // tracking permission ALLOW = a tracking-protection exception for this site
            GeckoHost.get().runtime().getStorageController().setPermission(trackingPermission,
                    on ? GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY : GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW);
        }
        sendPageScripts();
        session.reload();
    }

    @Override
    public void exitFullScreen() {
        session.exitFullScreen();
    }

    @Override
    public boolean handleBack() {
        if (fullScreen) {
            session.exitFullScreen();
            return true;
        }
        return false;
    }

    /** Opens the helper extension's message channel to this tab's page. */
    private java.util.function.Consumer<org.json.JSONArray> mediaCallback;

    /** Asks the page for its pictures, videos and sound; answers null when the page can't be asked. */
    public void findMedia(java.util.function.Consumer<org.json.JSONArray> done) {
        mediaCallback = done;
        send("media", null);
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> mediaFound(null), 4000);
    }

    private void mediaFound(org.json.JSONArray items) {
        java.util.function.Consumer<org.json.JSONArray> done = mediaCallback;
        mediaCallback = null;
        if (done != null) done.accept(items);
    }

    private void send(String type, JSONObject extra) {
        if (port == null) {
            return;
        }
        try {
            JSONObject o = extra == null ? new JSONObject() : extra;
            o.put("t", type);
            port.postMessage(o);
        } catch (Exception ignore) {
        }
    }

    /** YouTube cleaner and similar page scripts for the current page (shield off = none). */
    private void sendPageScripts() {
        if (port == null) {
            return;
        }
        String host = UrlInput.host(url);
        boolean shieldOff = !host.isEmpty() && BrowserDb.get().siteFlag(options.profile, host, "shield_off");
        String[] page = AdBlocker.get().geckoPage(url, shieldOff);
        try {
            JSONObject o = new JSONObject();
            o.put("css", page[0] == null ? "" : page[0]);
            o.put("js", page[1] == null ? "" : page[1]);
            send("page", o);
        } catch (Exception ignore) {
        }
    }

    // ---- video tools (video.js runs in every frame that has a video) ----

    private final java.util.Set<WebExtension.Port> videoPorts = new java.util.HashSet<>();
    private WebExtension.Port videoPort;
    private boolean hasVideo, videoPlaying, videoPortrait;
    private float speed = 1f;
    private boolean loop, audioOnly, stopAtEnd;

    private void onVideoReport(WebExtension.Port from, JSONObject m) {
        boolean fresh = videoPorts.add(from);
        // the frame that plays wins; a paused one only counts when nothing else is known
        if (m.optBoolean("playing") || videoPort == null || videoPort == from) {
            videoPort = from;
            hasVideo = m.optBoolean("has");
            videoPlaying = m.optBoolean("playing");
            videoPortrait = m.optInt("h") > m.optInt("w");
            if (!videoPlaying && m.optDouble("cur", 0) > 5) {
                videoAt = m.optDouble("cur", 0);
                videoAtUrl = url;
            }
            if (resumeAt > 0 && hasVideo && m.optInt("w") > 0) {
                try {
                    from.postMessage(new JSONObject().put("t", "vcmd").put("c", "seek").put("v", resumeAt));
                } catch (Exception ignore) {
                }
                resumeAt = 0;
            }
        }
        if (fresh) {
            sendVideoSettings(from);
        }
        if (audioOnly && realAudioOnly() && !aoRequested && !com.conuse.browser.media.AudioOnlyPlayer.audioOnlyFor(this)) {
            aoRequested = true;
            videoCommand("aopause");
        }
        notifyVideo();
    }

    // ---- real audio only (update Phase 9.3) ----
    private boolean aoRequested;

    /** Pages where "Audio only" downloads no picture at all: YouTube videos (sound-only stream). */
    public boolean realAudioOnly() {
        return com.conuse.browser.downloads.YouTube.isVideo(url);
    }

    /** The app's sound-only player started or stopped for this tab. */
    public void onAudioOnlyChanged() {
        notifyVideo();
    }

    /** True while the app plays this tab's sound-only stream. */
    public boolean audioOnlyStreaming() {
        return com.conuse.browser.media.AudioOnlyPlayer.audioOnlyFor(this);
    }

    private void onVideoPosition(JSONObject m) {
        if (!audioOnly || !realAudioOnly() || com.conuse.browser.media.AudioOnlyPlayer.audioOnlyFor(this)) {
            return;
        }
        com.conuse.browser.media.AudioOnlyPlayer.start(this, url, m.optDouble("cur", 0), () -> {
            // no sound-only stream: fall back to the old way (hidden picture, smallest video stream)
            aoRequested = true;
            resumeVideoAt(-1);
            android.widget.Toast.makeText(org.telegram.messenger.ApplicationLoader.applicationContext, "Audio only: YouTube gave no sound-only stream, using the smallest video instead", android.widget.Toast.LENGTH_LONG).show();
        });
        notifyVideo();
    }

    /** Hands playback back to the page's video at {@code seconds} (-1 = where it is). */
    public void resumeVideoAt(double seconds) {
        if (videoPort != null) {
            try {
                videoPort.postMessage(new JSONObject().put("t", "vcmd").put("c", "aoresume").put("time", seconds));
            } catch (Exception ignore) {
            }
        }
    }

    private void notifyVideo() {
        if (listener != null) {
            listener.onVideo(this);
        }
    }

    private void sendVideoSettings(WebExtension.Port p) {
        try {
            p.postMessage(new JSONObject().put("t", "vset").put("speed", speed).put("loop", loop)
                    .put("audioOnly", audioOnly).put("stopAtEnd", stopAtEnd).put("background", BrowserStore.backgroundPlay())
                    .put("hidden", pageHidden).put("saver", com.conuse.battery.DataSaver.active()));
        } catch (Exception ignore) {
        }
    }

    private void sendVideoSettings() {
        for (WebExtension.Port p : videoPorts) {
            sendVideoSettings(p);
        }
    }

    public boolean hasVideo() {
        return hasVideo;
    }

    public boolean isVideoPlaying() {
        return videoPlaying;
    }

    public boolean isVideoPortrait() {
        return videoPortrait;
    }

    public float videoSpeed() {
        return speed;
    }

    public boolean videoLoop() {
        return loop;
    }

    public boolean videoAudioOnly() {
        return audioOnly;
    }

    public void setVideoSpeed(float value) {
        speed = value;
        if (com.conuse.browser.media.AudioOnlyPlayer.activeFor(this)) {
            com.conuse.browser.media.AudioOnlyPlayer.current().setSpeed(value);
        }
        sendVideoSettings();
    }

    public void setVideoLoop(boolean on) {
        loop = on;
        sendVideoSettings();
    }

    public void setVideoAudioOnly(boolean on) {
        audioOnly = on;
        if (on && realAudioOnly()) {
            // ask for the position first: the settings below may make the player reload its stream
            aoRequested = true;
            videoCommand("aopause"); // the page answers with its position ("vpos"), then the sound stream starts
        }
        sendVideoSettings();
        if (!on) {
            aoRequested = false;
            if (com.conuse.browser.media.AudioOnlyPlayer.audioOnlyFor(this)) {
                com.conuse.browser.media.AudioOnlyPlayer.stopCurrent(true);
            }
        }
        notifyVideo();
    }

    public void setStopAtEnd(boolean on) {
        stopAtEnd = on;
        sendVideoSettings();
    }

    // ---- browser hidden: the page may not pause its own video (background play) ----
    private boolean pageHidden;

    @Override
    public void setPageHidden(boolean hidden) {
        if (pageHidden != hidden) {
            pageHidden = hidden;
            sendVideoSettings();
        }
    }

    // ---- quality and captions (the site's own lists: YouTube, or the video's text tracks) ----
    public interface InfoCallback {
        void done(JSONObject info); // null = the page did not answer
    }

    private InfoCallback infoCallback;
    private Runnable infoTimeout;

    /** Asks the page for its qualities and captions. */
    public void videoInfo(InfoCallback cb) {
        if (videoPort == null) {
            cb.done(null);
            return;
        }
        if (infoTimeout != null) {
            org.telegram.messenger.AndroidUtilities.cancelRunOnUIThread(infoTimeout);
        }
        infoCallback = cb;
        infoTimeout = () -> onVideoInfo(null);
        org.telegram.messenger.AndroidUtilities.runOnUIThread(infoTimeout, 3000);
        videoCommand("info", null);
    }

    private void onVideoInfo(JSONObject m) {
        if (infoTimeout != null) {
            org.telegram.messenger.AndroidUtilities.cancelRunOnUIThread(infoTimeout);
            infoTimeout = null;
        }
        InfoCallback cb = infoCallback;
        infoCallback = null;
        if (cb != null) {
            cb.done(m);
        }
    }

    /** Command with one value: "quality" (id) or "caption" (id, "" = off). */
    public void videoCommand(String c, String value) {
        if (videoPort != null) {
            try {
                JSONObject o = new JSONObject().put("t", "vcmd").put("c", c);
                if (value != null) o.put("v", value);
                videoPort.postMessage(o);
            } catch (Exception ignore) {
            }
        }
    }

    /** Acts on the video directly: "play", "pause", "back" or "fwd" (10 seconds). */
    public void videoCommand(String c) {
        if (videoPort != null) {
            try {
                videoPort.postMessage(new JSONObject().put("t", "vcmd").put("c", c));
            } catch (Exception ignore) {
            }
        }
    }

    /** Fills the page with the video (before Picture-in-Picture) or puts it back. */
    public void setVideoPopup(boolean on) {
        if (videoPort != null) {
            try {
                videoPort.postMessage(new JSONObject().put("t", "vpopup").put("on", on));
            } catch (Exception ignore) {
            }
        }
    }

    private boolean siteShieldOn() {
        String host = UrlInput.host(url);
        return BrowserStore.shield() && (host.isEmpty() || !BrowserDb.get().siteFlag(options.profile, host, "shield_off"));
    }

    // ---- delegates ----

    private final class HelperMessages implements WebExtension.MessageDelegate {
        @Override
        public void onConnect(WebExtension.Port p) {
            p.setDelegate(new WebExtension.PortDelegate() {
                @Override
                public void onPortMessage(Object message, WebExtension.Port from) {
                    if (!(message instanceof JSONObject)) {
                        return;
                    }
                    JSONObject m = (JSONObject) message;
                    switch (m.optString("t")) {
                        case "video":
                            onVideoReport(from, m);
                            break;
                        case "vpos":
                            onVideoPosition(m);
                            break;
                        case "vlog":
                            com.conuse.browser.media.MediaLog.add("page: " + m.optString("m"));
                            break;
                        case "vinfo":
                            onVideoInfo(m);
                            break;
                        case "vended":
                            com.conuse.browser.media.MediaCenter.get().onVideoEnded(GeckoEngine.this);
                            break;
                        case "hello":
                            port = from;
                            sendPageScripts();
                            break;
                        case "media":
                            mediaFound(m.optJSONArray("items"));
                            break;
                        case "edited":
                            hold(HOLD_FORM_MS);
                            break;
                        case "meta":
                            if (listener != null) {
                                listener.onMeta(GeckoEngine.this, m.optString("title"), m.optString("icon"));
                            }
                            break;
                        case "reader":
                            if (listener != null) {
                                listener.onReader(GeckoEngine.this, m.optBoolean("on"), m.optBoolean("ok"));
                            }
                            break;
                    }
                }

                @Override
                public void onDisconnect(WebExtension.Port from) {
                    if (port == from) {
                        port = null;
                    }
                    videoPorts.remove(from);
                    if (videoPort == from) {
                        videoPort = null;
                        hasVideo = false;
                        notifyVideo();
                    }
                }
            });
        }
    }

    private final class Progress implements GeckoSession.ProgressDelegate {
        @Override
        public void onSessionStateChange(GeckoSession s, GeckoSession.SessionState state) {
            if (s == session) {
                savedState = state; // kept for waking up after sleep
            }
        }

        @Override
        public void onPageStart(GeckoSession s, String u) {
            attachViewIfNeeded();
            url = u;
            holdUntil = 0; // a new page: the form was sent or left
            if (u != null && PAYMENT.matcher(u.toLowerCase(java.util.Locale.ROOT)).find()) {
                hold(HOLD_FORM_MS); // the UPI / bank app or the OTP message comes now
            }
            progress = 5;
            blocked = 0;
            videoPorts.clear();
            videoPort = null;
            hasVideo = false;
            videoPlaying = false;
            stopAtEnd = false;
            boolean on = siteShieldOn();
            if (session.getSettings().getUseTrackingProtection() != on) {
                session.getSettings().setUseTrackingProtection(on);
            }
            if (listener != null) {
                listener.onPageStarted(GeckoEngine.this, u);
                listener.onBlocked(GeckoEngine.this, 0);
            }
        }

        @Override
        public void onPageStop(GeckoSession s, boolean success) {
            progress = 100;
            if (listener != null) {
                listener.onPageFinished(GeckoEngine.this, url);
            }
        }

        @Override
        public void onProgressChange(GeckoSession s, int p) {
            progress = p;
            if (listener != null) {
                listener.onProgress(GeckoEngine.this, p);
            }
        }

        @Override
        public void onSecurityChange(GeckoSession s, SecurityInformation info) {
            if (listener != null) {
                listener.onSecurity(GeckoEngine.this, info != null && info.isSecure);
            }
        }
    }

    private final class Navigation implements GeckoSession.NavigationDelegate {
        @Override
        public void onLocationChange(GeckoSession s, String u, List<GeckoSession.PermissionDelegate.ContentPermission> perms, Boolean hasUserGesture) {
            attachViewIfNeeded();
            if (u != null && !u.equals(url) && com.conuse.browser.media.AudioOnlyPlayer.audioOnlyFor(GeckoEngine.this)) {
                // another video (or page): its own sound stream is fetched when its video reports in
                com.conuse.browser.media.AudioOnlyPlayer.stopCurrent(false);
            }
            if (u != null && !u.equals(url)) {
                aoRequested = false;
            }
            if (u != null) {
                url = u;
            }
            trackingPermission = null;
            if (perms != null) {
                for (GeckoSession.PermissionDelegate.ContentPermission p : perms) {
                    if (p.permission == GeckoSession.PermissionDelegate.PERMISSION_TRACKING) {
                        trackingPermission = p;
                    }
                }
            }
            if (listener != null) {
                listener.onLocation(GeckoEngine.this, url);
            }
        }

        @Override
        public void onCanGoBack(GeckoSession s, boolean can) {
            canBack = can;
            if (listener != null) {
                listener.onNavigationState(GeckoEngine.this);
            }
        }

        @Override
        public void onCanGoForward(GeckoSession s, boolean can) {
            canForward = can;
            if (listener != null) {
                listener.onNavigationState(GeckoEngine.this);
            }
        }

        @Override
        public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest request) {
            String u = request.uri == null ? "" : request.uri;
            String scheme = Uri.parse(u).getScheme();
            boolean asked = request.isDirectNavigation || android.os.SystemClock.uptimeMillis() - lastPageTouch < 5000;
            // Conuse: a chat / post / invite link opens in Conuse itself, not as Telegram's web page
            if (asked && com.conuse.links.TelegramLinks.opensInApp(u) && openExternal(u)) {
                return GeckoResult.deny();
            }
            if (scheme == null || isWebScheme(scheme)) {
                return GeckoResult.allow();
            }
            // tel:, mailto:, intent:, market:, whatsapp: ... go to the app that handles them.
            // 2026-12-15: only when the person touched the page in the last few seconds (a tap on a link,
            // or a redirect it started). Without this, pages popped up "Open with Play Store" by
            // themselves right after loading (seen on linktr.ee and m.youtube.com; Gecko marked those as
            // user gestures because Conuse itself had opened the page).
            if (android.os.SystemClock.uptimeMillis() - lastPageTouch < 5000) {
                openExternal(u);
            }
            return GeckoResult.deny();
        }

        @Override
        public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String u) {
            // target=_blank / window.open that Gecko's pop-up blocker allowed: open it in a new tab
            if (listener != null && u != null && !u.isEmpty()) {
                listener.onNewTab(GeckoEngine.this, u);
            }
            return GeckoResult.fromValue(null);
        }

        @Override
        public GeckoResult<String> onLoadError(GeckoSession s, String u, WebRequestError error) {
            return GeckoResult.fromValue(ErrorPage.html(u, error));
        }
    }

    private static boolean isWebScheme(String scheme) {
        switch (scheme) {
            case "http":
            case "https":
            case "about":
            case "data":
            case "blob":
            case "javascript":
            case "file":
            case "resource":
            case "moz-extension":
            case "view-source":
                return true;
            default:
                return false;
        }
    }

    private boolean openExternal(String u) {
        EngineUi e = ui;
        if (e == null || e.activity() == null) {
            return false;
        }
        try {
            Intent intent;
            if (u.startsWith("intent:")) {
                intent = Intent.parseUri(u, Intent.URI_INTENT_SCHEME);
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                intent.setComponent(null);
                intent.setSelector(null);
                String fallback = intent.getStringExtra("browser_fallback_url");
                if (intent.resolveActivity(e.activity().getPackageManager()) == null) {
                    if (fallback != null && fallback.startsWith("http")) {
                        loadUrl(fallback);
                    }
                    return true;
                }
            } else {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE);
                if (u.startsWith("tg:") || com.conuse.links.TelegramLinks.opensInApp(u)) {
                    intent.setClass(e.activity(), org.telegram.ui.LaunchActivity.class); // Conuse: this app, not another Telegram app or the browser again
                }
            }
            hold(HOLD_FORM_MS); // the page waits for the other app (UPI, bank, sign-in)
            e.activity().startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | java.net.URISyntaxException ignore) {
        } catch (Exception ex) {
            FileLog.e(ex);
        }
        return false;
    }

    private final class Content implements GeckoSession.ContentDelegate {
        @Override
        public void onTitleChange(GeckoSession s, String t) {
            title = t == null ? "" : t;
            if (!options.incognito) {
                BrowserDb.get().setHistoryTitle(options.profile, url, title);
            }
            if (listener != null) {
                listener.onTitle(GeckoEngine.this, title);
            }
        }

        @Override
        public void onFullScreen(GeckoSession s, boolean full) {
            fullScreen = full;
            if (listener != null) {
                listener.onFullScreen(GeckoEngine.this, full);
            }
        }

        @Override
        public void onCloseRequest(GeckoSession s) {
            if (listener != null) {
                listener.onCloseRequest(GeckoEngine.this);
            }
        }

        @Override
        public void onContextMenu(GeckoSession s, int x, int y, ContextElement element) {
            if (listener != null && element != null) {
                listener.onContextMenu(GeckoEngine.this, element.linkUri, element.srcUri, element.type, element.linkText);
            }
        }

        @Override
        public void onExternalResponse(GeckoSession s, WebResponse response) {
            String type = header(response, "Content-Type");
            String disposition = header(response, "Content-Disposition");
            long length = -1;
            try {
                length = Long.parseLong(header(response, "Content-Length"));
            } catch (Exception ignore) {
            }
            if (response.body != null) {
                // kept for the download: a file made by a form or a one-time link cannot be asked for again
                com.conuse.browser.downloads.PageBody.keep(response.uri, response.body, header(response, "Content-Encoding") == null ? length : -1);
            }
            if (listener != null) {
                listener.onDownload(GeckoEngine.this, response.uri, org.mozilla.geckoview.GeckoSession.getDefaultUserAgent(), disposition, type, length);
            }
        }

        @Override
        public void onCrash(GeckoSession s) {
            onPageProcessLost();
            if (listener != null) {
                listener.onCrash(GeckoEngine.this);
            }
        }

        @Override
        public void onKill(GeckoSession s) {
            onPageProcessLost();
            if (listener != null) {
                listener.onCrash(GeckoEngine.this);
            }
        }
    }

    private static String header(WebResponse r, String name) {
        if (r.headers == null) {
            return null;
        }
        for (java.util.Map.Entry<String, String> e : r.headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    private final class Blocking implements ContentBlocking.Delegate {
        @Override
        public void onContentBlocked(GeckoSession s, ContentBlocking.BlockEvent event) {
            if (event.getAntiTrackingCategory() != 0 || event.getSafeBrowsingCategory() != 0) {
                blocked++;
                if (listener != null) {
                    listener.onBlocked(GeckoEngine.this, blocked);
                }
            }
        }
    }

    private volatile java.util.List<String[]> historyEntries = new java.util.ArrayList<>();
    private volatile int historyIndex = -1;

    @Override
    public java.util.List<String[]> historyEntries() {
        return historyEntries;
    }

    @Override
    public int historyIndex() {
        return historyIndex;
    }

    @Override
    public void goToHistory(int index) {
        if (index >= 0 && index < historyEntries.size()) {
            session.gotoHistoryIndex(index);
        }
    }

    private final class History implements GeckoSession.HistoryDelegate {
        @Override
        public void onHistoryStateChange(GeckoSession s, GeckoSession.HistoryDelegate.HistoryList list) {
            java.util.ArrayList<String[]> out = new java.util.ArrayList<>();
            for (GeckoSession.HistoryDelegate.HistoryItem item : list) {
                out.add(new String[]{item.getTitle(), item.getUri()});
            }
            historyEntries = out;
            historyIndex = list.getCurrentIndex();
        }

        @Override
        public GeckoResult<Boolean> onVisited(GeckoSession s, String u, String lastVisitedURL, int flags) {
            if ((flags & GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL) != 0
                    && (flags & GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE) == 0
                    && (flags & GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE_PERMANENT) == 0) {
                BrowserDb.get().addHistory(options.profile, u, title);
                return GeckoResult.fromValue(true);
            }
            return GeckoResult.fromValue(false);
        }
    }
}

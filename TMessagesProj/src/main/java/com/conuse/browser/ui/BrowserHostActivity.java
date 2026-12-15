/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.Manifest;
import android.app.Activity;
import android.app.SearchManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.browser.AdBlocker;
import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.data.Profiles;
import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.engine.EngineUi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LineProgressView;

import java.util.ArrayList;
import java.util.List;

/**
 * Conuse's browser screen: its own Activity (own task), so links from any app open here, Picture in
 * Picture works per video, and Telegram's screens stay untouched. Brave-like layout: address bar at the
 * bottom (setting: top), swipe the bar to switch tabs, shield button with the blocked count, tab
 * grid, menu. The engine sits behind {@link BrowserEngine}; tabs live in {@link Tabs}.
 */
public class BrowserHostActivity extends Activity implements BrowserEngine.Listener, EngineUi, com.conuse.browser.ext.ExtensionUi.TabHost, com.conuse.browser.media.MediaCenter.Screen {

    public static final String ACTION_NEW_TAB = "com.conuse.browser.NEW_TAB";
    public static final String ACTION_NEW_INCOGNITO = "com.conuse.browser.NEW_INCOGNITO";
    public static final String ACTION_SCAN_QR = "com.conuse.browser.SCAN_QR";
    public static final String ACTION_DOWNLOADS = "com.conuse.browser.DOWNLOADS";
    /** Extra: open the URL in an existing YouTube tab when there is one. */
    public static final String EXTRA_REUSE_SITE = "conuse_reuse_site";

    private static final int REQ_VOICE = 51, REQ_FILES = 52, REQ_PERMS = 53;

    private static BrowserHostActivity visible;

    private FrameLayout root;
    private LinearLayout column;
    private LinearLayout bar;
    private FrameLayout webBox;
    private NewTabPage newTabPage;
    private LineProgressView progress;
    private TextView addressText;
    private EditText addressEdit;
    private ImageView lockIcon, micButton, qrButton, clearButton;
    private TextView shieldCount;
    private ImageView shieldIcon;
    private TextView tabsButton;
    private ImageView backButton, forwardButton; // update Phase 9.2: always-visible arrows
    private ScrollView suggestBox;
    private LinearLayout suggestList;
    private FindBar findBar;
    private boolean fullScreen;
    private boolean barTop;

    private BrowserEngine.Result<Uri[]> pendingFiles;
    private BrowserEngine.Result<Boolean> pendingPerms;

    public static BrowserHostActivity visible() {
        return visible;
    }

    /** Opens the browser (new tab with {@code url}, or the new-tab page when url is null). */
    public static void open(Context context, String url) {
        Intent i = new Intent(context, BrowserHostActivity.class);
        if (url != null) {
            i.setAction(Intent.ACTION_VIEW).setData(Uri.parse(url));
            i.putExtra(EXTRA_REUSE_SITE, true);
        }
        if (!(context instanceof Activity)) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(i);
    }

    /** Telegram's link handler hands web links here (see Browser.openUrl). Back returns to the chat. */
    public static boolean openFromTelegram(Context context, Uri uri) {
        try {
            Intent i = new Intent(context, BrowserHostActivity.class).setAction(Intent.ACTION_VIEW).setData(uri);
            if (!(context instanceof Activity)) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(i);
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    // ---- lifecycle ----

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Fast start: the browser needs none of Telegram's client (accounts, connections). It is started a
        // little later, after the browser is on screen, so notifications and the chat list keep working.
        AndroidUtilities.runOnUIThread(ApplicationLoader::postInitApplication, 3000);
        AndroidUtilities.checkDisplaySize(this, getResources().getConfiguration());
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // Conuse fix (2026-12-10): the app opts into Android's new back handling
            // (enableOnBackInvokedCallback=true), so Android 13+ never calls onBackPressed() here and Back left
            // the browser at once (video kept playing behind, page history ignored). Route Back to it again.
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
        }
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        android.content.IntentFilter popupFilter = new android.content.IntentFilter(POPUP_COMMAND);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(popupButtons, popupFilter, android.content.Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(popupButtons, popupFilter);
        }
        buildUi();
        boolean cold = savedInstanceState == null || Tabs.list.isEmpty();
        if (Tabs.list.isEmpty()) {
            showPlaceholder(getIntent());
        }
        // the engine (GeckoRuntime, extensions) starts right after the first frame is drawn
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                root.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    com.conuse.browser.data.BrowserDb.migrateOldPrefs();
                    com.conuse.browser.ext.ExtensionUi.attach(BrowserHostActivity.this);
                    AdBlocker.get().updateIfDue();
                    engineReady = true;
                    if (cold) {
                        handleIntent(getIntent(), true);
                    } else {
                        showCurrent();
                    }
                });
                return true;
            }
        });
    }

    private boolean engineReady;
    private FrameLayout tabStrip;
    private boolean stripBottom, imeUp; // update Phase 10: Telegram | Browser switcher at the bottom
    private TextView videoButton;
    private boolean popupWanted;
    /** In-app floating mini player (2026-12-10); null when none. */
    private MiniPlayerWindow mini;
    private boolean miniPip;
    private AlertDialog focusDialog;

    /** First frame before any engine exists: the new-tab page, or the address of the link being opened. */
    private void showPlaceholder(Intent intent) {
        AndroidUtilities.removeFromParent(newTabPage);
        webBox.addView(newTabPage, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        Uri data = intent == null ? null : intent.getData();
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) && data != null) {
            newTabPage.setVisibility(View.GONE);
            addressText.setText(displayUrl(data.toString()));
            progress.setVisibility(View.VISIBLE);
            progress.setProgress(0.05f, false);
        } else {
            newTabPage.setVisibility(View.VISIBLE);
            newTabPage.reload(ACTION_NEW_INCOGNITO.equals(intent == null ? null : intent.getAction()));
        }
        tabsButton.setText(String.valueOf(Math.max(1, Tabs.list.size())));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!engineReady) {
            return; // the pending start picks up this intent
        }
        handleIntent(intent, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = this;
        setMiniPicture(true);
        com.conuse.ui.AppTabs.markBrowserUsed(); // Conuse battery: early warm-up only after recent use
        QuietTabs.setBrowserVisible(true);
        if (tabStrip != null && stripBottom != com.conuse.ui.AppTabs.atBottom()) {
            placeTabStrip(); // changed in Telegram's settings meanwhile
        }
        com.conuse.browser.media.MediaCenter.get().setBrowserVisible(true, this);
        if (focusDialog != null && !com.conuse.browser.media.MediaCenter.get().isFocusOver()) {
            focusDialog.dismiss(); // extended from the notification
        }
        if (engineReady) {
            com.conuse.browser.ext.ExtensionUi.attach(this);
        }
        Tabs.Tab t = Tabs.current();
        if (t != null) {
            t.engine.attachContext(this);
            t.engine.onResume();
            t.engine.refreshPageRules();
        }
        if (barTop != BrowserStore.addressBarTop()) {
            recreate();
            return;
        }
        if (newTabPage != null && t != null && t.newTabPage) {
            newTabPage.reload(t.incognito());
        }
        updateBar();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (visible == this) {
            visible = null;
        }
        if (!inPopup()) {
            com.conuse.browser.media.MediaCenter.get().setBrowserVisible(false, this);
        }
        Tabs.Tab t = Tabs.current();
        if (t != null) {
            t.engine.onPause();
            captureThumb(t);
        }
        Tabs.saveSession();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mini != null) {
            com.conuse.browser.media.AudioOnlyPlayer p = com.conuse.browser.media.AudioOnlyPlayer.current();
            if (p != null && p.isMini()) p.setSurfaceView(null);
            mini.remove();
            mini = null;
        }
        if (com.conuse.browser.media.AudioOnlyPlayer.miniListener != null) {
            com.conuse.browser.media.AudioOnlyPlayer.miniListener = null;
        }
        try {
            unregisterReceiver(popupButtons);
        } catch (Exception ignore) {
        }
        for (Tabs.Tab t : Tabs.list) {
            if (t.engine.view().getParent() == webBox) {
                webBox.removeView(t.engine.view());
            }
            t.engine.setListener(null);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        AndroidUtilities.checkDisplaySize(this, newConfig);
        if (BrowserEngine.EngineFactory.usesGecko() && com.conuse.browser.engine.gecko.GeckoHost.isStarted()) {
            com.conuse.browser.engine.gecko.GeckoHost.get().onConfigurationChanged(newConfig);
        }
    }

    // ---- intents ----

    private void handleIntent(Intent intent, boolean firstStart) {
        String action = intent == null ? null : intent.getAction();
        Uri data = intent == null ? null : intent.getData();
        if (firstStart && Tabs.list.isEmpty() && BrowserStore.restoreSession()) {
            for (String u : Tabs.savedUrls()) {
                Tabs.create(this, BrowserEngine.TabOptions.normal(), u);
            }
            Tabs.current = Tabs.list.size() - 1;
        }
        if (Intent.ACTION_VIEW.equals(action) && data != null) {
            String url = data.toString();
            boolean reuse = intent.getBooleanExtra(EXTRA_REUSE_SITE, false);
            if (reuse && reuseSiteTab(url)) {
                return;
            }
            Tabs.Tab t = Tabs.create(this, BrowserEngine.TabOptions.normal(), url);
            t.external = !reuse;
            select(t);
        } else if (Intent.ACTION_WEB_SEARCH.equals(action) || Intent.ACTION_SEARCH.equals(action)) {
            String q = intent.getStringExtra(SearchManager.QUERY);
            select(Tabs.create(this, BrowserEngine.TabOptions.normal(), TextUtils.isEmpty(q) ? null : BrowserStore.resolve(q)));
        } else if (Intent.ACTION_SEND.equals(action)) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            select(Tabs.create(this, BrowserEngine.TabOptions.normal(), TextUtils.isEmpty(text) ? null : BrowserStore.resolve(firstUrl(text))));
        } else if (com.conuse.ui.AppTabs.ACTION_SWITCH.equals(action)) {
            // the Browser tab at the top: show the browser as it was (a new tab only when there is none)
            if (Tabs.list.isEmpty()) {
                select(Tabs.create(this, BrowserEngine.TabOptions.normal(), null));
            } else {
                showCurrent();
            }
        } else if (ACTION_NEW_INCOGNITO.equals(action)) {
            select(Tabs.create(this, BrowserEngine.TabOptions.incognito(), null));
        } else if (ACTION_SCAN_QR.equals(action)) {
            ensureSomeTab();
            scanQr();
        } else if (ACTION_DOWNLOADS.equals(action)) {
            ensureSomeTab();
            openDownloads();
        } else {
            // every start shows a fresh new-tab page (reusing an empty one)
            Tabs.Tab empty = null;
            for (Tabs.Tab t : Tabs.list) {
                if (t.newTabPage && !t.incognito()) {
                    empty = t;
                }
            }
            select(empty != null ? empty : Tabs.create(this, BrowserEngine.TabOptions.normal(), null));
        }
    }

    private static String firstUrl(String text) {
        java.util.regex.Matcher m = android.util.Patterns.WEB_URL.matcher(text);
        return m.find() ? m.group() : text;
    }

    private void ensureSomeTab() {
        if (Tabs.list.isEmpty()) {
            select(Tabs.create(this, BrowserEngine.TabOptions.normal(), null));
        } else {
            showCurrent();
        }
    }

    /** YouTube links from inside Conuse reuse the YouTube tab instead of piling up tabs. */
    private boolean reuseSiteTab(String url) {
        if (!UrlInput.isYouTube(UrlInput.host(url))) {
            return false;
        }
        for (Tabs.Tab t : Tabs.list) {
            if (!t.incognito() && !t.newTabPage && UrlInput.isYouTube(UrlInput.host(t.engine.url()))) {
                select(t);
                if (!BrowserStore.YOUTUBE_URL.equals(url) && !url.equals(t.engine.url())) {
                    t.engine.loadUrl(url);
                }
                return true;
            }
        }
        return false;
    }

    // ---- UI ----

    private int barColor() {
        Tabs.Tab t = Tabs.current();
        if (t != null && t.incognito()) {
            return 0xff2b2a33;
        }
        return Theme.getColor(Theme.key_windowBackgroundWhite);
    }

    private int textColor() {
        Tabs.Tab t = Tabs.current();
        return t != null && t.incognito() ? 0xffeeeeee : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
    }

    private int iconColor() {
        Tabs.Tab t = Tabs.current();
        return t != null && t.incognito() ? 0xffd0d0d0 : Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon);
    }

    private ImageView icon(int res, Runnable click) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        if (click != null) {
            v.setOnClickListener(x -> click.run());
        }
        return v;
    }

    private void buildUi() {
        barTop = BrowserStore.addressBarTop();
        root = new FrameLayout(this);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), 0, dp(4), 0);

        FrameLayout shield = new FrameLayout(this);
        shieldIcon = icon(R.drawable.conuse_ic_shield, this::showShield);
        shield.addView(shieldIcon, LayoutHelper.createFrame(44, 44, Gravity.CENTER));
        shieldCount = new TextView(this);
        shieldCount.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9);
        shieldCount.setTypeface(AndroidUtilities.bold());
        shieldCount.setTextColor(Color.WHITE);
        shieldCount.setGravity(Gravity.CENTER);
        shieldCount.setPadding(dp(3), 0, dp(3), 0);
        GradientDrawable badge = new GradientDrawable();
        badge.setCornerRadius(dp(7));
        badge.setColor(0xffe0533f);
        shieldCount.setBackground(badge);
        shield.addView(shieldCount, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 14, Gravity.TOP | Gravity.RIGHT, 0, 4, 2, 0));
        bar.addView(shield, LayoutHelper.createLinear(44, 48));

        // Back / Forward (narrower on small phones so the address box keeps room)
        int navW = getResources().getConfiguration().screenWidthDp < 340 ? 34 : 40;
        backButton = icon(R.drawable.msg_arrow_back, this::navBack);
        backButton.setContentDescription("Back");
        backButton.setOnLongClickListener(v -> {
            showTabHistory();
            return true;
        });
        bar.addView(backButton, LayoutHelper.createLinear(navW, 48));
        forwardButton = icon(R.drawable.msg_arrow_back, this::navForward);
        forwardButton.setRotation(180);
        forwardButton.setContentDescription("Forward");
        forwardButton.setOnLongClickListener(v -> {
            showTabHistory();
            return true;
        });
        bar.addView(forwardButton, LayoutHelper.createLinear(navW, 48));

        FrameLayout pill = new FrameLayout(this);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(20));
        pill.setBackground(pillBg);
        LinearLayout pillRow = new LinearLayout(this);
        pillRow.setGravity(Gravity.CENTER_VERTICAL);
        lockIcon = new ImageView(this);
        lockIcon.setImageResource(R.drawable.conuse_ic_lock);
        lockIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pillRow.addView(lockIcon, LayoutHelper.createLinear(14, 14, 12, 0, 0, 0));
        addressText = new TextView(this);
        addressText.setSingleLine(true);
        addressText.setEllipsize(TextUtils.TruncateAt.END);
        addressText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        addressText.setGravity(Gravity.CENTER_VERTICAL);
        addressText.setOnClickListener(v -> startEditing());
        pillRow.addView(addressText, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 8, 0, 8, 0));
        addressEdit = new EditText(this);
        addressEdit.setSingleLine(true);
        addressEdit.setBackground(null);
        addressEdit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        addressEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressEdit.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressEdit.setSelectAllOnFocus(true);
        addressEdit.setPadding(0, 0, 0, 0);
        addressEdit.setVisibility(View.GONE);
        addressEdit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submit(addressEdit.getText().toString());
                return true;
            }
            return false;
        });
        addressEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (addressEdit.getVisibility() == View.VISIBLE) {
                    clearButton.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                    updateSuggestions(s.toString());
                }
            }
        });
        addressEdit.setOnFocusChangeListener((v, has) -> {
            if (!has) {
                stopEditing();
            }
        });
        pillRow.addView(addressEdit, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 8, 0, 4, 0));
        clearButton = icon(R.drawable.msg_close, () -> addressEdit.setText(""));
        clearButton.setVisibility(View.GONE);
        pillRow.addView(clearButton, LayoutHelper.createLinear(36, 36));
        micButton = icon(R.drawable.input_mic, this::voiceSearch);
        micButton.setVisibility(View.GONE);
        pillRow.addView(micButton, LayoutHelper.createLinear(36, 36));
        qrButton = icon(R.drawable.msg_qr_mini, this::scanQr);
        qrButton.setVisibility(View.GONE);
        pillRow.addView(qrButton, LayoutHelper.createLinear(36, 36, 0, 0, 4, 0));
        pill.addView(pillRow, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        bar.addView(pill, LayoutHelper.createLinear(0, 40, 1f, 2, 0, 2, 0));

        tabsButton = new TextView(this);
        tabsButton.setGravity(Gravity.CENTER);
        tabsButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        tabsButton.setTypeface(AndroidUtilities.bold());
        FrameLayout tabsWrap = new FrameLayout(this);
        tabsWrap.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        tabsWrap.addView(tabsButton, LayoutHelper.createFrame(22, 22, Gravity.CENTER));
        tabsWrap.setOnClickListener(v -> showTabs());
        tabsWrap.setOnLongClickListener(v -> {
            newTab(false);
            return true;
        });
        bar.addView(tabsWrap, LayoutHelper.createLinear(44, 48));
        bar.addView(icon(R.drawable.ic_ab_other, this::showMenu), LayoutHelper.createLinear(40, 48));

        // swipe left/right on the bar = previous/next tab
        GestureDetector swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || addressEdit.getVisibility() == View.VISIBLE) {
                    return false;
                }
                float dx = e2.getX() - e1.getX();
                if (Math.abs(dx) > dp(60) && Math.abs(vx) > Math.abs(vy) * 1.5f && Math.abs(vx) > dp(300)) {
                    switchTab(dx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        View.OnTouchListener swipeTouch = (v, ev) -> swipe.onTouchEvent(ev) && ev.getAction() != MotionEvent.ACTION_DOWN;
        addressText.setOnTouchListener((v, ev) -> {
            if (swipe.onTouchEvent(ev)) {
                ev.setAction(MotionEvent.ACTION_CANCEL);
                v.onTouchEvent(ev);
                return true;
            }
            return false;
        });
        bar.setOnTouchListener(swipeTouch);

        progress = new LineProgressView(this);
        progress.setProgressColor(Theme.getColor(Theme.key_featuredStickers_addButton));

        webBox = new FrameLayout(this);
        newTabPage = new NewTabPage(this, new NewTabPage.Host() {
            @Override
            public void open(String url) {
                submit(url);
            }

            @Override
            public void search() {
                startEditing();
            }
        });
        suggestBox = new ScrollView(this);
        suggestList = new LinearLayout(this);
        suggestList.setOrientation(LinearLayout.VERTICAL);
        suggestBox.addView(suggestList);
        suggestBox.setVisibility(View.GONE);

        videoButton = new TextView(this);
        videoButton.setText("♪ Audio · Popup");
        videoButton.setTextColor(Color.WHITE);
        videoButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        videoButton.setTypeface(AndroidUtilities.bold());
        videoButton.setGravity(Gravity.CENTER);
        videoButton.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable videoBg = new GradientDrawable();
        videoBg.setCornerRadius(dp(18));
        videoBg.setColor(0xcc202124);
        videoButton.setBackground(videoBg);
        videoButton.setOnClickListener(v -> showVideoSheet());

        findBar = new FindBar(this);
        findBar.setVisibility(View.GONE);

        tabStrip = new FrameLayout(this);
        if (barTop) {
            column.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52));
            column.addView(progress, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 2));
            column.addView(findBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
            column.addView(webBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
        } else {
            column.addView(webBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
            column.addView(findBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
            column.addView(progress, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 2));
            column.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52));
        }
        placeTabStrip();
        setContentView(root);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        // edge-to-edge (Android 15+): keep the page and the bar clear of the status bar, navigation bar and keyboard
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (fullScreen) {
                v.setPadding(0, 0, 0, 0);
            } else {
                int bottom = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 30) {
                    bottom = Math.max(insets.getInsets(android.view.WindowInsets.Type.systemBars()).bottom,
                            insets.getInsets(android.view.WindowInsets.Type.ime()).bottom);
                }
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), bottom);
            }
            // a bottom switcher steps aside while the keyboard is up (the address box sits on the keyboard)
            boolean ime = Build.VERSION.SDK_INT >= 30 && insets.isVisible(android.view.WindowInsets.Type.ime());
            if (ime != imeUp) {
                imeUp = ime;
                v.post(this::updateStripVisibility);
            }
            return insets;
        });
        applyColors();
    }

    /** Puts the Telegram | Browser switcher at the top of the screen or as its lowest row. */
    private void placeTabStrip() {
        stripBottom = com.conuse.ui.AppTabs.atBottom();
        if (tabStrip.getParent() != null) {
            column.removeView(tabStrip);
        }
        if (stripBottom) {
            column.addView(tabStrip, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, com.conuse.ui.AppTabs.HEIGHT_DP));
        } else {
            column.addView(tabStrip, 0, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, com.conuse.ui.AppTabs.HEIGHT_DP));
        }
        updateStripVisibility();
    }

    private void updateStripVisibility() {
        if (tabStrip == null) return;
        boolean hide = fullScreen || inPopup() || (stripBottom && imeUp);
        tabStrip.setVisibility(hide ? View.GONE : View.VISIBLE);
    }

    private void applyColors() {
        int bg = barColor();
        bar.setBackgroundColor(bg);
        root.setBackgroundColor(bg);
        boolean incognito = Tabs.current() != null && Tabs.current().incognito();
        GradientDrawable pillBg = (GradientDrawable) ((View) addressText.getParent().getParent()).getBackground();
        pillBg.setColor(incognito ? 0xff42414d : Theme.getColor(Theme.key_windowBackgroundGray));
        addressText.setTextColor(textColor());
        addressEdit.setTextColor(textColor());
        addressText.setHintTextColor(incognito ? 0xffaaaaaa : Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        addressEdit.setHintTextColor(incognito ? 0xffaaaaaa : Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        PorterDuffColorFilter f = new PorterDuffColorFilter(iconColor(), PorterDuff.Mode.SRC_IN);
        for (int i = 0; i < bar.getChildCount(); i++) {
            tint(bar.getChildAt(i), f);
        }
        tint((View) lockIcon.getParent(), f);
        tabsButton.setTextColor(iconColor());
        GradientDrawable box = new GradientDrawable();
        box.setCornerRadius(dp(5));
        box.setStroke(dp(2), iconColor());
        tabsButton.setBackground(box);
        suggestBox.setBackgroundColor(incognito ? 0xff1c1b22 : Theme.getColor(Theme.key_windowBackgroundWhite));
        tabStrip.removeAllViews();
        tabStrip.addView(com.conuse.ui.AppTabs.strip(this, true, bg, textColor(),
                incognito ? 0xffffffff : Theme.getColor(Theme.key_featuredStickers_addButton)),
                LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        Window w = getWindow();
        w.setStatusBarColor(bg);
        w.setNavigationBarColor(bg);
        boolean light = AndroidUtilities.computePerceivedBrightness(bg) > 0.721f;
        AndroidUtilities.setLightStatusBar(w, light);
        AndroidUtilities.setLightNavigationBar(this, light);
        addressEdit.setHint(incognito ? "Search privately" : "Search or type address");
        addressText.setHint(addressEdit.getHint());
    }

    private static void tint(View v, PorterDuffColorFilter f) {
        if (v instanceof ImageView) {
            ((ImageView) v).setColorFilter(f);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                tint(g.getChildAt(i), f);
            }
        }
    }

    // ---- tabs ----

    private void select(Tabs.Tab t) {
        Tabs.current = Tabs.list.indexOf(t);
        showCurrent();
    }

    private void showCurrent() {
        Tabs.Tab t = Tabs.current();
        if (t == null) {
            if (Tabs.list.isEmpty()) {
                Tabs.create(this, BrowserEngine.TabOptions.normal(), null);
            }
            Tabs.current = Math.max(0, Math.min(Tabs.current, Tabs.list.size() - 1));
            t = Tabs.current();
        }
        for (Tabs.Tab other : Tabs.list) {
            if (other != t) {
                other.engine.setListener(null);
                other.engine.onPause();
            }
        }
        webBox.removeAllViews();
        AndroidUtilities.removeFromParent(t.engine.view());
        webBox.addView(t.engine.view(), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        AndroidUtilities.removeFromParent(newTabPage);
        webBox.addView(newTabPage, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        newTabPage.setVisibility(t.newTabPage ? View.VISIBLE : View.GONE);
        if (t.newTabPage) {
            newTabPage.reload(t.incognito());
        }
        AndroidUtilities.removeFromParent(suggestBox);
        webBox.addView(suggestBox, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        AndroidUtilities.removeFromParent(videoButton);
        webBox.addView(videoButton, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 36, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 12, 72));
        t.engine.attachContext(this);
        t.engine.setListener(this);
        t.engine.onResume();
        QuietTabs.onSelected(t);
        findBar.close();
        applyColors();
        updateBar();
    }

    void newTab(boolean incognito) {
        // user's choice: a new tab shows the home page (favourites); the recent list comes on tapping the search box
        stopEditing();
        select(Tabs.create(this, incognito ? BrowserEngine.TabOptions.incognito() : BrowserEngine.TabOptions.normal(), null));
    }

    void openInNewTab(String url, boolean incognito, boolean background) {
        Tabs.Tab cur = Tabs.current();
        Tabs.Tab t = Tabs.create(this, incognito ? BrowserEngine.TabOptions.incognito() : BrowserEngine.TabOptions.normal(), url);
        t.opener = cur;
        if (background && cur != null) {
            Tabs.current = Tabs.list.indexOf(cur);
            updateBar();
            Toast.makeText(this, "Opened in a new tab", Toast.LENGTH_SHORT).show();
        } else {
            select(t);
        }
    }

    void closeTab(Tabs.Tab t) {
        boolean wasExternal = t.external && t == Tabs.current();
        Tabs.close(t);
        if (wasExternal) {
            // back to the app that sent the link
            finish();
            return;
        }
        if (Tabs.list.isEmpty()) {
            Tabs.create(this, BrowserEngine.TabOptions.normal(), null);
            Tabs.current = 0;
        }
        showCurrent();
    }

    void selectTab(Tabs.Tab t) {
        select(t);
    }

    private void switchTab(int dir) {
        if (Tabs.list.size() < 2) {
            return;
        }
        Tabs.Tab cur = Tabs.current();
        if (cur != null) {
            captureThumb(cur);
        }
        int n = Tabs.list.size();
        Tabs.current = ((Tabs.current + dir) % n + n) % n;
        showCurrent();
    }

    private void captureThumb(Tabs.Tab t) {
        if (t.newTabPage) {
            return;
        }
        t.engine.capture(bmp -> {
            if (bmp != null) {
                int w = Math.min(bmp.getWidth(), dp(180));
                int h = Math.max(1, bmp.getHeight() * w / Math.max(1, bmp.getWidth()));
                try {
                    t.thumb = Bitmap.createScaledBitmap(bmp, w, h, true);
                } catch (Throwable ignore) {
                }
            }
        });
    }

    private void showTabs() {
        Tabs.Tab cur = Tabs.current();
        if (cur != null) {
            captureThumb(cur);
        }
        stopEditing();
        new TabSwitcher(this).show();
    }

    // ---- address bar ----

    private void updateBar() {
        Tabs.Tab t = Tabs.current();
        tabsButton.setText(String.valueOf(Tabs.list.size()));
        if (t == null) {
            return;
        }
        if (addressEdit.getVisibility() != View.VISIBLE) {
            String u = t.url();
            addressText.setText(t.newTabPage || u == null || u.equals("about:blank") ? "" : displayUrl(u));
        }
        boolean secure = !t.newTabPage && t.engine.url() != null && t.engine.url().startsWith("https://");
        lockIcon.setVisibility(secure ? View.VISIBLE : View.GONE);
        int p = t.newTabPage ? 100 : t.engine.progress();
        progress.setVisibility(p > 0 && p < 100 ? View.VISIBLE : View.INVISIBLE);
        progress.setProgress(p / 100f, false);
        int blocked = t.engine.blockedCount();
        shieldCount.setText(blocked > 99 ? "99+" : String.valueOf(blocked));
        shieldCount.setVisibility(blocked > 0 && !t.newTabPage ? View.VISIBLE : View.GONE);
        String host = UrlInput.host(t.engine.url());
        boolean shieldOn = BrowserStore.shield() && (host.isEmpty() || !BrowserDb.get().siteFlag(t.engine.profile(), host, "shield_off"));
        shieldIcon.setAlpha(shieldOn ? 1f : 0.4f);
        updateNavButtons(t);
        updateVideoButton();
    }

    private void updateNavButtons(Tabs.Tab t) {
        if (backButton == null) {
            return;
        }
        boolean page = t != null && !t.newTabPage;
        boolean back = page && t.engine.canGoBack();
        boolean fwd = page && t.engine.canGoForward();
        int color = iconColor();
        for (ImageView v : new ImageView[]{backButton, forwardButton}) {
            v.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.MULTIPLY));
        }
        backButton.setAlpha(back ? 1f : 0.3f);
        forwardButton.setAlpha(fwd ? 1f : 0.3f);
        // long-press works even when greyed out, as long as there is a history
        backButton.setLongClickable(page);
        forwardButton.setLongClickable(page);
    }

    private void navBack() {
        Tabs.Tab t = Tabs.current();
        if (t != null && !t.newTabPage && t.engine.canGoBack()) {
            t.engine.goBack();
        }
    }

    private void navForward() {
        Tabs.Tab t = Tabs.current();
        if (t != null && !t.newTabPage && t.engine.canGoForward()) {
            t.engine.goForward();
        }
    }

    /** Long-press on Back/Forward: this tab's history, newest first; the current page is marked. */
    void showTabHistory() {
        Tabs.Tab t = Tabs.current();
        if (t == null || t.newTabPage) {
            return;
        }
        java.util.List<String[]> entries = t.engine.historyEntries();
        int current = t.engine.historyIndex();
        if (entries.isEmpty()) {
            return;
        }
        int n = entries.size();
        CharSequence[] items = new CharSequence[n];
        for (int i = 0; i < n; i++) {
            String[] e = entries.get(n - 1 - i);
            String title = e[0] == null || e[0].isEmpty() ? displayUrl(e[1]) : e[0];
            items[i] = (n - 1 - i == current ? "● " : "") + title + "\n" + displayUrl(e[1]);
        }
        new AlertDialog.Builder(this)
                .setTitle("Tab history")
                .setItems(items, (d, which) -> {
                    int index = n - 1 - which;
                    if (index != current) {
                        t.engine.goToHistory(index);
                    }
                })
                .show();
    }

    /** "https://www.example.com/path" -> "example.com/path". */
    private static String displayUrl(String u) {
        String s = u;
        if (s.startsWith("https://")) s = s.substring(8);
        else if (s.startsWith("http://")) s = s.substring(7);
        if (s.startsWith("www.")) s = s.substring(4);
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private void startEditing() {
        Tabs.Tab t = Tabs.current();
        addressText.setVisibility(View.GONE);
        lockIcon.setVisibility(View.GONE);
        addressEdit.setVisibility(View.VISIBLE);
        micButton.setVisibility(View.VISIBLE);
        qrButton.setVisibility(View.VISIBLE);
        String u = t == null || t.newTabPage ? "" : t.engine.url();
        addressEdit.setText("about:blank".equals(u) ? "" : u);
        addressEdit.requestFocus();
        addressEdit.selectAll();
        AndroidUtilities.showKeyboard(addressEdit);
        suggestBox.setVisibility(View.VISIBLE);
        pickedUrls.clear();
        updateSuggestions("");
    }

    private void stopEditing() {
        if (addressEdit.getVisibility() != View.VISIBLE) {
            return;
        }
        AndroidUtilities.hideKeyboard(addressEdit);
        addressEdit.setVisibility(View.GONE);
        micButton.setVisibility(View.GONE);
        qrButton.setVisibility(View.GONE);
        clearButton.setVisibility(View.GONE);
        addressText.setVisibility(View.VISIBLE);
        suggestBox.setVisibility(View.GONE);
        addressEdit.clearFocus();
        updateBar();
    }

    /** Opens what was typed (address or search) in the current tab. */
    void submit(String typed) {
        if (typed == null || typed.trim().isEmpty()) {
            stopEditing();
            return;
        }
        String url = BrowserStore.resolve(typed);
        stopEditing();
        loadInCurrent(url);
    }

    void loadInCurrent(String url) {
        Tabs.Tab t = Tabs.current();
        if (t == null) {
            select(Tabs.create(this, BrowserEngine.TabOptions.normal(), url));
            return;
        }
        if (t.newTabPage) {
            t.newTabPage = false;
            newTabPage.setVisibility(View.GONE);
        }
        t.engine.loadUrl(url);
        updateBar();
    }

    private void updateSuggestions(String text) {
        Tabs.Tab t = Tabs.current();
        boolean incognito = t != null && t.incognito();
        String profile = t == null ? Profiles.current() : t.engine.profile();
        suggestList.removeAllViews();
        String q = text.trim();
        List<BrowserDb.Page> rows = new ArrayList<>();
        if (!q.isEmpty() || incognito) {
            pickedUrls.clear(); // typing leaves select mode
        }
        if (!incognito && q.isEmpty()) {
            recentList(profile);
            return;
        }
        if (!incognito) {
            {
                for (BrowserDb.Page b : BrowserDb.get().allBookmarks(profile)) {
                    if (!b.folder && rows.size() < 4 && ((b.url != null && b.url.contains(q)) || (b.title != null && b.title.toLowerCase().contains(q.toLowerCase())))) {
                        rows.add(b);
                    }
                }
                rows.addAll(BrowserDb.get().history(profile, q, 6));
            }
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (BrowserDb.Page p : rows) {
            if (p.url == null || !seen.add(p.url)) {
                continue;
            }
            suggestList.addView(suggestRow(p.label(), displayUrl(p.url), R.drawable.msg_recent, () -> submit(p.url)));
        }
        if (!q.isEmpty()) {
            suggestList.addView(suggestRow(q, "Search with " + BrowserStore.searchEngine().title, R.drawable.msg_search, () -> submit(q)), 0);
            if (!incognito && BrowserStore.searchSuggestions()) {
                fetchRemoteSuggestions(q);
            }
        }
    }

    // ---- recent list in the search box: Clear, hold to select, Select all, Delete ----
    private final java.util.LinkedHashSet<String> pickedUrls = new java.util.LinkedHashSet<>();

    private void recentList(String profile) {
        List<BrowserDb.Page> pages = BrowserDb.get().recentPages(profile, 30);
        if (pages.isEmpty()) {
            pickedUrls.clear();
            return;
        }
        boolean picking = !pickedUrls.isEmpty();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(6), dp(8), dp(2));
        TextView label = new TextView(this);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        label.setText(picking ? pickedUrls.size() + " selected" : "Recent  ·  hold a row to select");
        head.addView(label, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        if (picking) {
            boolean all = pickedUrls.size() >= pages.size();
            head.addView(headButton(all ? "Select none" : "Select all", () -> {
                if (all) {
                    pickedUrls.clear();
                } else {
                    for (BrowserDb.Page p : pages) pickedUrls.add(p.url);
                }
                updateSuggestions("");
            }));
            head.addView(headButton("Delete", () -> {
                int n = pickedUrls.size();
                for (String u : pickedUrls) BrowserDb.get().deleteHistoryUrl(profile, u);
                pickedUrls.clear();
                updateSuggestions("");
                Toast.makeText(this, n == 1 ? "Removed from history" : n + " removed from history", Toast.LENGTH_SHORT).show();
            }));
            head.addView(headButton("Cancel", () -> {
                pickedUrls.clear();
                updateSuggestions("");
            }));
        } else {
            head.addView(headButton("Clear", () -> new AlertDialog.Builder(this)
                    .setTitle("Clear search history?")
                    .setMessage("Removes all pages from this list and from History. Bookmarks and favourites stay.")
                    .setPositiveButton("Clear", (d, w) -> {
                        BrowserDb.get().clearHistory(profile);
                        updateSuggestions("");
                        Toast.makeText(this, "Search history cleared", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Cancel", null)
                    .show()));
        }
        suggestList.addView(head);
        for (BrowserDb.Page p : pages) {
            if (p.url == null) {
                continue;
            }
            boolean on = pickedUrls.contains(p.url);
            View row = suggestRow(p.label(), displayUrl(p.url), on ? R.drawable.msg_select : R.drawable.msg_recent, () -> {
                if (pickedUrls.isEmpty()) {
                    submit(p.url);
                } else {
                    if (!pickedUrls.remove(p.url)) pickedUrls.add(p.url);
                    updateSuggestions("");
                }
            });
            if (on) {
                row.setBackgroundColor(Theme.multAlpha(Theme.getColor(Theme.key_featuredStickers_addButton), 0.15f));
            }
            row.setOnLongClickListener(v -> {
                if (!pickedUrls.remove(p.url)) pickedUrls.add(p.url);
                updateSuggestions("");
                return true;
            });
            suggestList.addView(row);
        }
    }

    private TextView headButton(String text, Runnable click) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        b.setTypeface(AndroidUtilities.bold());
        b.setTextColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        b.setBackground(Theme.getSelectorDrawable(false));
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private View suggestRow(String title, String sub, int icon, Runnable click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Theme.getSelectorDrawable(false));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
        row.addView(iv, LayoutHelper.createLinear(24, 24, 16, 0, 16, 0));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView a = new TextView(this);
        a.setText(title);
        a.setSingleLine(true);
        a.setEllipsize(TextUtils.TruncateAt.END);
        a.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        a.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        texts.addView(a);
        if (sub != null && !sub.isEmpty()) {
            TextView b = new TextView(this);
            b.setText(sub);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            b.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            texts.addView(b);
        }
        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 8, 16, 8));
        row.setOnClickListener(v -> click.run());
        return row;
    }

    private void fetchRemoteSuggestions(String q) {
        final String query = q;
        Utilities.searchQueue.cancelRunnable(pendingSuggest);
        pendingSuggest = () -> {
            List<String> found = SearchSuggestions.fetch(query);
            AndroidUtilities.runOnUIThread(() -> {
                if (addressEdit.getVisibility() != View.VISIBLE || !addressEdit.getText().toString().trim().equals(query)) {
                    return;
                }
                int at = 1;
                for (String s : found) {
                    if (s.equalsIgnoreCase(query)) continue;
                    suggestList.addView(suggestRow(s, null, R.drawable.msg_search, () -> submit(s)), Math.min(at++, suggestList.getChildCount()));
                    if (at > 5) break;
                }
            });
        };
        Utilities.searchQueue.postRunnable(pendingSuggest, 250);
    }

    private Runnable pendingSuggest;

    // ---- engine listener ----

    private boolean isCurrent(BrowserEngine tab) {
        Tabs.Tab t = Tabs.current();
        return t != null && t.engine == tab;
    }

    private Tabs.Tab tabOf(BrowserEngine e) {
        for (Tabs.Tab t : Tabs.list) {
            if (t.engine == e) return t;
        }
        return null;
    }

    @Override
    public void onPageStarted(BrowserEngine tab, String url) {
        if (isCurrent(tab)) updateBar();
    }

    @Override
    public void onPageFinished(BrowserEngine tab, String url) {
        if (isCurrent(tab)) updateBar();
        Tabs.saveSession();
    }

    @Override
    public void onProgress(BrowserEngine tab, int percent) {
        if (isCurrent(tab)) updateBar();
    }

    @Override
    public void onTitle(BrowserEngine tab, String title) {
        if (isCurrent(tab)) updateBar();
    }

    @Override
    public void onLocation(BrowserEngine tab, String url) {
        if (isCurrent(tab)) updateBar();
    }

    @Override
    public void onNavigationState(BrowserEngine tab) {
        if (isCurrent(tab)) updateBar();
    }

    @Override
    public void onBlocked(BrowserEngine tab, int count) {
        if (isCurrent(tab)) updateBar();
    }

    @Override
    public void onSecurity(BrowserEngine tab, boolean secure) {
        if (isCurrent(tab)) updateBar();
    }

    @Override
    public void onMeta(BrowserEngine tab, String title, String iconUrl) {
        if (tab.isIncognito() || iconUrl == null || iconUrl.isEmpty()) {
            return;
        }
        SiteIcons.remember(tab.url(), iconUrl);
    }

    @Override
    public void onDownload(BrowserEngine tab, String url, String userAgent, String contentDisposition, String mimeType, long length) {
        // a link that only downloaded something leaves an empty tab behind: close it once the user decided
        DownloadUi.start(this, url, userAgent, contentDisposition, mimeType, tab.url(), () -> {
            Tabs.Tab t = tabOf(tab);
            if (t != null && t.external && !tab.canGoBack() && (tab.url() == null || tab.url().equals(url) || "about:blank".equals(tab.url()))) {
                Tabs.close(t);
                if (Tabs.list.isEmpty()) finish(); else showCurrent();
            }
        });
    }

    @Override
    public void onNewTab(BrowserEngine tab, String url) {
        openInNewTab(url, tab.isIncognito(), false);
    }

    @Override
    public void onReader(BrowserEngine tab, boolean on, boolean ok) {
        if (!ok) {
            Toast.makeText(this, "Reader mode isn't available on this page", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onCloseRequest(BrowserEngine tab) {
        Tabs.Tab t = tabOf(tab);
        if (t != null) closeTab(t);
    }

    @Override
    public void onCrash(BrowserEngine tab) {
        if (isCurrent(tab)) {
            Toast.makeText(this, "The page stopped working. Reloading…", Toast.LENGTH_SHORT).show();
            tab.reload();
        }
    }

    @Override
    public void onFullScreen(BrowserEngine tab, boolean full) {
        if (!isCurrent(tab)) return;
        fullScreen = full;
        root.requestApplyInsets();
        bar.setVisibility(full ? View.GONE : View.VISIBLE);
        tabStrip.setVisibility(full ? View.GONE : View.VISIBLE);
        progress.setVisibility(full ? View.GONE : View.INVISIBLE);
        findBar.close();
        View decor = getWindow().getDecorView();
        if (full) {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            // rotate for this video only; the rest of the app keeps its own orientation
            com.conuse.browser.engine.gecko.GeckoEngine ve = videoEngine();
            setRequestedOrientation(ve != null && ve.isVideoPortrait() ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else {
            decor.setSystemUiVisibility(0);
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            updateBar();
        }
    }

    @Override
    public void onContextMenu(BrowserEngine tab, String linkUrl, String srcUrl, int type, String linkText) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (!TextUtils.isEmpty(linkUrl)) {
            labels.add("Open in new tab");
            actions.add(() -> openInNewTab(linkUrl, tab.isIncognito(), true));
            labels.add("Open in incognito tab");
            actions.add(() -> openInNewTab(linkUrl, true, false));
            labels.add("Copy link");
            actions.add(() -> copy(linkUrl));
            labels.add("Share link");
            actions.add(() -> share(linkUrl, linkText));
            labels.add("Download link");
            actions.add(() -> DownloadUi.start(this, linkUrl, null, null, null, tab.url()));
        }
        if (!TextUtils.isEmpty(srcUrl) && type != 0) {
            String what = type == 1 ? "image" : type == 2 ? "video" : "audio";
            labels.add("Open " + what + " in new tab");
            actions.add(() -> openInNewTab(srcUrl, tab.isIncognito(), false));
            labels.add("Download " + what);
            actions.add(() -> DownloadUi.start(this, srcUrl, null, null, null, tab.url()));
            labels.add("Copy " + what + " address");
            actions.add(() -> copy(srcUrl));
        }
        if (labels.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(!TextUtils.isEmpty(linkUrl) ? linkUrl : srcUrl)
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    // ---- actions used by menu / sheets ----

    void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("link", text));
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
        }
    }

    void share(String url, String title) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
        if (!TextUtils.isEmpty(title)) send.putExtra(Intent.EXTRA_SUBJECT, title);
        try {
            startActivity(Intent.createChooser(send, "Share"));
        } catch (Exception ignore) {
        }
    }

    void showFind() {
        Tabs.Tab t = Tabs.current();
        if (t == null || t.newTabPage) return;
        findBar.open(t.engine);
    }

    void openDownloads() {
        startActivity(new Intent(this, DownloadsActivity.class));
    }

    /** YouTube pages offer qualities; other pages list the media the page holds. */
    void downloadMedia(BrowserEngine e) {
        String url = e.url();
        if (com.conuse.browser.downloads.YouTube.isVideo(url) || com.conuse.browser.downloads.YouTube.isPlaylist(url)) {
            DownloadUi.youtube(this, url);
        } else if (e instanceof com.conuse.browser.engine.gecko.GeckoEngine) {
            ((com.conuse.browser.engine.gecko.GeckoEngine) e).findMedia(found ->
                    DownloadUi.pageMedia(this, found, org.mozilla.geckoview.GeckoSession.getDefaultUserAgent(), url));
        } else {
            android.widget.Toast.makeText(this, "Listing page media needs the Gecko engine. Long-press a picture or video instead.", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    void scanQr() {
        stopEditing();
        try {
            org.telegram.ui.CameraScanActivity.showAsSheet(this, false, org.telegram.ui.CameraScanActivity.TYPE_QR,
                    new org.telegram.ui.CameraScanActivity.CameraScanActivityDelegate() {
                        @Override
                        public void didFindQr(String text) {
                            AndroidUtilities.runOnUIThread(() -> onQr(text));
                        }
                    });
        } catch (Throwable e) {
            FileLog.e(e);
            Toast.makeText(this, "Camera is not available", Toast.LENGTH_SHORT).show();
        }
    }

    private void onQr(String text) {
        if (text == null) return;
        String t = text.trim();
        if (t.startsWith("http://") || t.startsWith("https://") || UrlInput.resolve(t, UrlInput.Engine.DUCKDUCKGO).startsWith("http") && !t.contains(" ")) {
            openInNewTab(BrowserStore.resolve(t), Tabs.current() != null && Tabs.current().incognito(), false);
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("QR code")
                    .setMessage(t)
                    .setPositiveButton("Search", (d, w) -> submit(t))
                    .setNegativeButton("Copy", (d, w) -> copy(t))
                    .show();
        }
    }

    private void voiceSearch() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to search");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (Exception e) {
            Toast.makeText(this, "Voice search isn't available on this phone", Toast.LENGTH_SHORT).show();
        }
    }

    private void showMenu() {
        stopEditing();
        new BrowserMenu(this).show();
    }

    private void showShield() {
        stopEditing();
        new ShieldSheet(this).show();
    }

    void onShieldChanged() {
        updateBar();
    }

    void reopenAfterSettings() {
        applyColors();
        updateBar();
    }

    // ---- extension tabs ----

    @Override
    public void adoptTab(BrowserEngine engine) {
        engine.setPageRules(AdBlocker.get());
        Tabs.Tab t = new Tabs.Tab(engine);
        t.opener = Tabs.current();
        Tabs.list.add(t);
        select(t);
    }

    @Override
    public void openUrlInNewTab(String url) {
        openInNewTab(url, false, false);
    }

    // ---- video, popup player, focus time ----

    private com.conuse.browser.engine.gecko.GeckoEngine videoEngine() {
        Tabs.Tab t = Tabs.current();
        if (t == null || t.newTabPage || !(t.engine instanceof com.conuse.browser.engine.gecko.GeckoEngine)) {
            return null;
        }
        com.conuse.browser.engine.gecko.GeckoEngine e = (com.conuse.browser.engine.gecko.GeckoEngine) t.engine;
        return e.hasVideo() ? e : null;
    }

    private void updateVideoButton() {
        com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
        videoButton.setVisibility(e != null && !inPopup() ? View.VISIBLE : View.GONE);
        // named after what people look for: audio only and the floating player (speed, loop… are inside too)
        if (e != null) {
            // update Phase 9.3: say when no picture is downloaded at all
            videoButton.setText(!e.videoAudioOnly() ? "♪ Audio · Popup"
                    : e.audioOnlyStreaming() ? "♪ Audio only: saving data" : "♪ Audio only");
        }
    }

    @Override
    public void onVideo(BrowserEngine tab) {
        if (isCurrent(tab)) updateVideoButton();
        // keep the popup's play/pause button in step with the video
        com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
        if (inPopup() && e != null && e == tab && Build.VERSION.SDK_INT >= 26) {
            try {
                setPictureInPictureParams(popupParams(e));
            } catch (Exception ex) {
                FileLog.e(ex);
            }
        }
    }

    private void showVideoSheet() {
        com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
        if (e != null) {
            VideoSheet sheet = new VideoSheet(this, e);
            sheet.setOnDismissListener(d -> updateVideoButton());
            sheet.show();
        }
    }

    private boolean inPopup() {
        return Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode();
    }

    /** Turns only this screen; leaving full screen or the browser restores the normal orientation. */
    void rotateVideo() {
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        setRequestedOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    /**
     * "Popup player": YouTube videos go to the in-app mini player (the page goes back to the feed);
     * other sites use Android's picture-in-picture as before.
     */
    void enterPopup() {
        com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
        if (e != null && isYouTubeVideo(e.url())) {
            startMiniPlayer(e);
            return;
        }
        enterSystemPopup();
    }

    static boolean isYouTubeVideo(String url) {
        if (url == null) return false;
        String host = com.conuse.browser.core.UrlInput.host(url);
        return host != null && (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be"))
                && (url.contains("/watch") || url.contains("/shorts/") || host.equals("youtu.be"));
    }

    private void startMiniPlayer(com.conuse.browser.engine.gecko.GeckoEngine e) {
        if (fullScreen) {
            e.exitFullScreen();
        }
        String url = e.url();
        double pos = com.conuse.browser.media.MediaCenter.get().positionSeconds();
        boolean portrait = e.isVideoPortrait() || url.contains("/shorts/");
        com.conuse.browser.media.AudioOnlyPlayer.stopCurrent(false);
        removeMiniWindow();
        mini = newMiniWindow(portrait);
        com.conuse.browser.media.AudioOnlyPlayer.miniListener = this::removeMiniWindow;
        // the page's own video stops (and must not be restarted by our background-play watchdog)
        e.videoCommand("userpause");
        e.videoCommand("pause");
        boolean wentBack = e.canGoBack();
        com.conuse.browser.media.AudioOnlyPlayer.startMini(e, url, pos, mini.surface(), () -> {
            com.conuse.browser.media.MediaLog.add("mini player failed, system popup instead");
            removeMiniWindow();
            if (wentBack && e.canGoForward()) {
                e.goForward();
            }
            Toast.makeText(this, "This video can't play in the popup player", Toast.LENGTH_SHORT).show();
        }, () -> com.conuse.browser.media.AudioOnlyPlayer.stopCurrent(false));
        if (wentBack) {
            e.goBack(); // the feed / search results come back where they were
        }
        com.conuse.browser.media.MediaLog.add("mini player started, page back=" + wentBack);
    }

    private MiniPlayerWindow newMiniWindow(boolean portrait) {
        return new MiniPlayerWindow(root, portrait, new MiniPlayerWindow.Host() {
            @Override
            public void onMiniClose() {
                com.conuse.browser.media.AudioOnlyPlayer.stopCurrent(false); // frees decoder, sound and notification
            }

            @Override
            public void onMiniExpand() {
                String page = miniPageUrl();
                com.conuse.browser.media.AudioOnlyPlayer p = com.conuse.browser.media.AudioOnlyPlayer.current();
                com.conuse.browser.engine.BrowserEngine owner = p != null ? p.engine() : null;
                double at = com.conuse.browser.media.AudioOnlyPlayer.stopAndGetPosition(false);
                if (page == null) return;
                // back to the tab the video came from (another tab may be open now)
                for (Tabs.Tab t : Tabs.list) {
                    if (t.engine == owner && Tabs.current() != t) {
                        select(t);
                        break;
                    }
                }
                loadInCurrent(withTime(page, at));
            }
        });
    }

    private String miniPageUrl() {
        com.conuse.browser.media.AudioOnlyPlayer p = com.conuse.browser.media.AudioOnlyPlayer.current();
        return p != null && p.isMini() ? p.pageUrl() : null;
    }

    private static String withTime(String url, double seconds) {
        if (seconds < 1) return url;
        String u = url.replaceAll("([?&])t=[^&]*&?", "$1");
        if (u.endsWith("?") || u.endsWith("&")) u = u.substring(0, u.length() - 1);
        return u + (u.contains("?") ? "&" : "?") + "t=" + (int) seconds + "s";
    }

    private void removeMiniWindow() {
        if (mini != null) {
            mini.remove();
            mini = null;
        }
        if (miniPip && inPopup()) {
            moveTaskToBack(false); // nothing left to show in the system popup
        }
    }

    private void setMiniPicture(boolean on) {
        com.conuse.browser.media.AudioOnlyPlayer p = com.conuse.browser.media.AudioOnlyPlayer.current();
        if (p == null || !p.isMini()) return;
        if (on && mini == null) {
            // screen was recreated while the player ran: show its window again
            mini = newMiniWindow(p.engine().isVideoPortrait());
            com.conuse.browser.media.AudioOnlyPlayer.miniListener = this::removeMiniWindow;
        }
        if (on && mini != null) p.setSurfaceView(mini.surface());
        p.setPictureVisible(on);
    }

    private void enterSystemPopup() {
        com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
        if (e == null || Build.VERSION.SDK_INT < 26 || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            Toast.makeText(this, "Popup player isn't available on this phone", Toast.LENGTH_SHORT).show();
            return;
        }
        popupWanted = true;
        e.setVideoPopup(true);
        setPopupChrome(true);
        boolean wasPlaying = e.isVideoPlaying();
        boolean ok = false;
        try {
            ok = enterPictureInPictureMode(popupParams(e));
        } catch (Exception ex) {
            FileLog.e(ex);
        }
        if (ok && wasPlaying) {
            // some players (YouTube) pause when their video is moved to fill the window: carry on playing
            for (long delay : new long[]{700, 1600, 3000}) {
                AndroidUtilities.runOnUIThread(() -> {
                    com.conuse.browser.engine.gecko.GeckoEngine v = videoEngine();
                    if (inPopup() && v != null && !v.isVideoPlaying()) v.videoCommand("play");
                }, delay);
            }
        }
        if (!ok) {
            popupWanted = false;
            e.setVideoPopup(false);
            setPopupChrome(false);
            new AlertDialog.Builder(this)
                    .setTitle("Allow popup player")
                    .setMessage("Turn on \"Picture-in-picture\" for Conuse in Android settings.")
                    .setPositiveButton("Open settings", (d, w) -> {
                        try {
                            startActivity(new Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", Uri.parse("package:" + getPackageName())));
                        } catch (Exception ignore) {
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }
    }

    /** Size and the buttons in the popup window: back 10 s, play or pause, forward 10 s. */
    private android.app.PictureInPictureParams popupParams(com.conuse.browser.engine.gecko.GeckoEngine e) {
        java.util.List<android.app.RemoteAction> actions = new java.util.ArrayList<>();
        actions.add(popupAction(android.R.drawable.ic_media_rew, "Back 10 seconds", "back", 1));
        boolean playing = e.isVideoPlaying();
        actions.add(popupAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? "Pause" : "Play",
                playing ? "pause" : "play", 2));
        actions.add(popupAction(android.R.drawable.ic_media_ff, "Forward 10 seconds", "fwd", 3));
        return new android.app.PictureInPictureParams.Builder()
                .setAspectRatio(e.isVideoPortrait() ? new android.util.Rational(9, 16) : new android.util.Rational(16, 9))
                .setActions(actions)
                .build();
    }

    private static final String POPUP_COMMAND = "com.conuse.browser.POPUP_COMMAND";

    /** The popup window's buttons; registered only by this screen, so nothing outside the app can send them. */
    private final android.content.BroadcastReceiver popupButtons = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, Intent intent) {
            com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
            String cmd = intent.getStringExtra("c");
            if (e != null && cmd != null) e.videoCommand(cmd);
        }
    };

    private android.app.RemoteAction popupAction(int icon, String title, String command, int request) {
        Intent i = new Intent(POPUP_COMMAND).setPackage(getPackageName()).putExtra("c", command);
        android.app.PendingIntent p = android.app.PendingIntent.getBroadcast(this, 7600 + request, i, android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
        return new android.app.RemoteAction(android.graphics.drawable.Icon.createWithResource("android", icon), title, title, p);
    }

    private void setPopupChrome(boolean popup) {
        int v = popup || fullScreen ? View.GONE : View.VISIBLE;
        bar.setVisibility(v);
        tabStrip.setVisibility(v);
        if (!popup) updateStripVisibility();
        progress.setVisibility(popup ? View.GONE : View.INVISIBLE);
        videoButton.setVisibility(popup ? View.GONE : videoEngine() != null ? View.VISIBLE : View.GONE);
        root.requestApplyInsets();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        com.conuse.browser.media.AudioOnlyPlayer p = com.conuse.browser.media.AudioOnlyPlayer.current();
        if (mini != null && p != null && p.isMini() && p.isPlaying() && Build.VERSION.SDK_INT >= 26
                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            mini.setFilled(true);
            setPopupChrome(true);
            try {
                miniPip = enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder()
                        .setAspectRatio(mini.isPortrait() ? new android.util.Rational(9, 16) : new android.util.Rational(16, 9)).build());
            } catch (Exception ex) {
                miniPip = false;
            }
            if (!miniPip) {
                mini.setFilled(false);
                setPopupChrome(false);
            }
            return;
        }
        com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
        if (fullScreen && e != null && e.isVideoPlaying() && BrowserStore.autoPopup()) {
            enterSystemPopup();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, Configuration newConfig) {
        super.onPictureInPictureModeChanged(inPip, newConfig);
        if (!inPip && miniPip) {
            miniPip = false;
            if (mini != null) {
                mini.setFilled(false);
            }
        }
        if (!inPip && popupWanted) {
            popupWanted = false;
            com.conuse.browser.engine.gecko.GeckoEngine e = videoEngine();
            boolean wasPlaying = e != null && (e.isVideoPlaying() || com.conuse.browser.media.MediaCenter.get().isPlaying());
            if (e != null) {
                // until we know whether the popup was expanded or swiped away, the page may not pause
                // its video (YouTube pauses when it leaves the popup); onResume lifts this if expanded
                e.setPageHidden(true);
                e.setVideoPopup(false);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (visible == this) {
                    return; // expanded back to the browser
                }
                // swiped away / closed: keep playing in the background (only Pause or Stop stop it),
                // unless background play is switched off
                com.conuse.browser.media.MediaLog.add("popup closed, background play=" + BrowserStore.backgroundPlay());
                if (!BrowserStore.backgroundPlay()) {
                    com.conuse.browser.media.MediaCenter.get().stop();
                } else if (wasPlaying && e != null && !e.isVideoPlaying() && !com.conuse.browser.media.MediaCenter.get().isPlaying()) {
                    e.videoCommand("play");
                }
            }, 700);
        }
        setPopupChrome(inPip);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!inPopup()) {
            setMiniPicture(false); // battery: sound only while nobody can see the picture
        }
        if (!inPopup()) {
            QuietTabs.setBrowserVisible(false); // update Phase 11: Telegram section / other app -> tabs go quiet
        }
        if (!BrowserStore.backgroundPlay() && !inPopup()) {
            com.conuse.browser.media.MediaCenter.get().pause();
        }
    }

    @Override
    public void onFocusTimeOver() {
        if (isFinishing() || isDestroyed() || inPopup() || (focusDialog != null && focusDialog.isShowing())) return;
        com.conuse.browser.media.MediaCenter c = com.conuse.browser.media.MediaCenter.get();
        focusDialog = new AlertDialog.Builder(this)
                .setTitle("Your time is over")
                .setItems(new CharSequence[]{"5 more minutes", "10 more minutes", "15 more minutes", "Close browser"}, (d, which) -> {
                    if (which < 3) c.extendFocus(5 * (which + 1));
                    else c.closeForToday();
                })
                .create();
        focusDialog.setCancelable(false);
        focusDialog.show();
    }

    @Override
    public void closeBrowser() {
        com.conuse.ui.AppTabs.switchToTelegram(this);
    }

    // ---- EngineUi ----

    @Override
    public Activity activity() {
        return this;
    }

    @Override
    public void requestPermissions(String[] permissions, BrowserEngine.Result<Boolean> granted) {
        boolean all = true;
        for (String p : permissions) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) all = false;
        }
        if (all) {
            granted.done(true);
            return;
        }
        pendingPerms = granted;
        requestPermissions(permissions, REQ_PERMS);
    }

    @Override
    public void pickFiles(String[] mimeTypes, boolean multiple, boolean capture, BrowserEngine.Result<Uri[]> picked) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        String type = "*/*";
        if (mimeTypes != null && mimeTypes.length == 1 && mimeTypes[0] != null && mimeTypes[0].contains("/")) {
            type = mimeTypes[0];
        } else if (mimeTypes != null && mimeTypes.length > 1) {
            i.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        }
        i.setType(type);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        pendingFiles = picked;
        try {
            startActivityForResult(Intent.createChooser(i, "Choose file"), REQ_FILES);
        } catch (Exception e) {
            pendingFiles = null;
            picked.done(null);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS && pendingPerms != null) {
            boolean ok = grantResults.length > 0;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) ok = false;
            }
            BrowserEngine.Result<Boolean> cb = pendingPerms;
            pendingPerms = null;
            cb.done(ok);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) {
                submit(r.get(0));
            }
        } else if (requestCode == REQ_FILES) {
            BrowserEngine.Result<Uri[]> cb = pendingFiles;
            pendingFiles = null;
            if (cb == null) return;
            if (resultCode != RESULT_OK || data == null) {
                cb.done(null);
                return;
            }
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    uris.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            cb.done(uris.toArray(new Uri[0]));
        }
    }

    // ---- back ----

    @Override
    public void onBackPressed() {
        Tabs.Tab t = Tabs.current();
        if (addressEdit.getVisibility() == View.VISIBLE) {
            stopEditing();
            return;
        }
        if (findBar.getVisibility() == View.VISIBLE) {
            findBar.close();
            return;
        }
        if (t != null && t.engine.handleBack()) {
            return;
        }
        if (t != null && !t.newTabPage && t.engine.canGoBack()) {
            t.engine.goBack();
            return;
        }
        if (mini != null) {
            // browser history is used up: the next Back closes the popup player, the one after goes to Telegram
            com.conuse.browser.media.AudioOnlyPlayer.stopCurrent(false);
            return;
        }
        if (t != null && t.external) {
            closeTab(t);
            return;
        }
        if (t != null && t.opener != null && Tabs.list.contains(t.opener)) {
            Tabs.Tab back = t.opener;
            Tabs.close(t);
            select(back);
            return;
        }
        // keep tabs (and any playing media) alive: back goes to the Telegram tab
        com.conuse.ui.AppTabs.switchToTelegram(this);
    }

    static boolean canDraw(Context c) {
        return Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(c);
    }

    /** Helper for permission strings used by the menu. */
    static String[] cameraPerms() {
        return new String[]{Manifest.permission.CAMERA};
    }
}

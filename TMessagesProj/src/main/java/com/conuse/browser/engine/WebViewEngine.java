/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.graphics.Bitmap;
import android.os.Message;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;

/** {@link BrowserEngine} on Android's WebView. */
public final class WebViewEngine implements BrowserEngine {

    private final MutableContextWrapper contextWrapper;
    private final WebView web;
    private Listener listener;
    private volatile PageRules rules;
    private volatile String pageUrl = "";
    private int progress;
    private boolean earlyInjected;
    private androidx.webkit.ScriptHandler startScript;
    private String startScriptText;
    /** Set when the WebView can't run document-start scripts: then the script runs at page start instead. */
    private String fallbackStartScript;
    private java.util.Set<String> fallbackOrigins;

    @SuppressLint("SetJavaScriptEnabled")
    WebViewEngine(Context context) {
        contextWrapper = new MutableContextWrapper(context);
        web = new WebView(contextWrapper);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                PageRules r = rules;
                if (r == null || request.isForMainFrame()) {
                    return null;
                }
                String url = request.getUrl().toString();
                if (r.shouldBlock(url, pageUrl)) {
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String rawScheme = request.getUrl().getScheme();
                String scheme = rawScheme == null ? null : rawScheme.toLowerCase(java.util.Locale.ROOT);
                if (scheme == null || scheme.equals("http") || scheme.equals("https") || scheme.equals("about") || scheme.equals("data") || scheme.equals("blob")) {
                    return false;
                }
                // intent:, tg:, mailto: … open in the matching app
                try {
                    android.content.Intent i = android.content.Intent.parseUri(request.getUrl().toString(), android.content.Intent.URI_INTENT_SCHEME);
                    i.addCategory(android.content.Intent.CATEGORY_BROWSABLE);
                    i.setComponent(null);
                    i.setSelector(null);
                    view.getContext().startActivity(i);
                } catch (Exception ignore) {
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                pageUrl = url == null ? "" : url;
                earlyInjected = false;
                runScript(true);
                if (listener != null) {
                    listener.onPageStarted(WebViewEngine.this, url);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageUrl = url == null ? pageUrl : url;
                runScript(false);
                if (listener != null) {
                    listener.onPageFinished(WebViewEngine.this, url);
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                // in-page navigation (YouTube changes pages without reloading)
                pageUrl = url == null ? pageUrl : url;
                runScript(false);
                if (listener != null) {
                    listener.onPageFinished(WebViewEngine.this, url);
                }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress = newProgress;
                if (newProgress > 30 && !earlyInjected) {
                    earlyInjected = true;
                    runScript(true);
                }
                if (listener != null) {
                    listener.onProgress(WebViewEngine.this, newProgress);
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (listener != null) {
                    listener.onTitle(WebViewEngine.this, title);
                }
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                if (!isUserGesture) {
                    return false; // pop-ups without a tap are blocked
                }
                if (resultMsg != null && resultMsg.obj instanceof WebView.WebViewTransport) {
                    final WebView temp = new WebView(contextWrapper);
                    final boolean[] handled = {false};
                    temp.setWebViewClient(new WebViewClient() {
                        private void deliver(String targetUrl) {
                            if (handled[0]) {
                                return;
                            }
                            handled[0] = true;
                            if (targetUrl != null && !targetUrl.isEmpty() && listener != null) {
                                listener.onNewTab(WebViewEngine.this, targetUrl);
                            }
                            try {
                                temp.stopLoading();
                                temp.destroy();
                            } catch (Exception ignore) {
                            }
                        }

                        @Override
                        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                            deliver(req.getUrl().toString());
                            return true;
                        }

                        @Override
                        public void onPageStarted(WebView v, String url, Bitmap favicon) {
                            deliver(url);
                        }
                    });
                    ((WebView.WebViewTransport) resultMsg.obj).setWebView(temp);
                    resultMsg.sendToTarget();
                    return true;
                }
                WebView.HitTestResult hit = view.getHitTestResult();
                String url = hit != null && hit.getType() != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE ? hit.getExtra() : null;
                if (url != null && listener != null) {
                    listener.onNewTab(WebViewEngine.this, url);
                }
                return false;
            }
        });
        web.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            if (listener != null) {
                listener.onDownload(this, url, userAgent, contentDisposition, mimetype, contentLength);
            }
        });
    }

    private void runScript(boolean early) {
        if (early && fallbackStartScript != null && fallbackOrigins != null) {
            String origin = originOf(pageUrl);
            if (fallbackOrigins.contains(origin)) {
                try {
                    web.evaluateJavascript(fallbackStartScript, null);
                } catch (Exception ignore) {
                }
            }
        }
        PageRules r = rules;
        if (r == null) {
            return;
        }
        String js = early ? r.documentStartScript(pageUrl) : r.pageScript(pageUrl);
        if (js != null && !js.isEmpty()) {
            try {
                web.evaluateJavascript(js, null);
            } catch (Exception ignore) {
            }
        }
    }

    @Override
    public View view() {
        return web;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setPageRules(PageRules rules) {
        this.rules = rules;
    }

    private static String originOf(String url) {
        if (url == null) {
            return "";
        }
        int s = url.indexOf("://");
        if (s < 0) {
            return "";
        }
        int e = url.indexOf('/', s + 3);
        return (e < 0 ? url : url.substring(0, e)).toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public void setOriginStartScript(String script, java.util.Set<String> origins) {
        if (android.text.TextUtils.equals(script, startScriptText)) {
            return;
        }
        startScriptText = script;
        if (startScript != null) {
            try {
                startScript.remove();
            } catch (Exception ignore) {
            }
            startScript = null;
        }
        fallbackStartScript = null;
        fallbackOrigins = null;
        if (script == null || origins == null || origins.isEmpty()) {
            return;
        }
        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                startScript = androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, script, origins);
                return;
            }
        } catch (Exception ignore) {
        }
        fallbackStartScript = script;
        fallbackOrigins = origins;
    }

    @Override
    public void loadUrl(String url) {
        pageUrl = url;
        web.loadUrl(url);
    }

    @Override
    public String url() {
        String u = web.getUrl();
        return u == null ? pageUrl : u;
    }

    @Override
    public String title() {
        String t = web.getTitle();
        return t == null ? "" : t;
    }

    @Override
    public int progress() {
        return progress;
    }

    @Override
    public boolean canGoBack() {
        return web.canGoBack();
    }

    @Override
    public void goBack() {
        web.goBack();
    }

    @Override
    public boolean canGoForward() {
        return web.canGoForward();
    }

    @Override
    public void goForward() {
        web.goForward();
    }

    @Override
    public java.util.List<String[]> historyEntries() {
        java.util.ArrayList<String[]> out = new java.util.ArrayList<>();
        android.webkit.WebBackForwardList list = web.copyBackForwardList();
        for (int i = 0; i < list.getSize(); i++) {
            android.webkit.WebHistoryItem item = list.getItemAtIndex(i);
            out.add(new String[]{item.getTitle(), item.getUrl()});
        }
        return out;
    }

    @Override
    public int historyIndex() {
        return web.copyBackForwardList().getCurrentIndex();
    }

    @Override
    public void goToHistory(int index) {
        int steps = index - historyIndex();
        if (steps != 0 && web.canGoBackOrForward(steps)) {
            web.goBackOrForward(steps);
        }
    }

    @Override
    public void reload() {
        web.reload();
    }

    @Override
    public void stop() {
        web.stopLoading();
    }

    @Override
    public void onPause() {
        web.onPause();
    }

    @Override
    public void onResume() {
        web.onResume();
    }

    @Override
    public void attachContext(Context context) {
        if (context != null) {
            contextWrapper.setBaseContext(context);
        }
    }

    @Override
    public void refreshPageRules() {
        PageRules r = rules;
        String js = r == null ? null : r.pageScript(pageUrl);
        if (js != null && !js.isEmpty()) {
            try {
                web.evaluateJavascript(js, null);
            } catch (Exception ignore) {
            }
        } else {
            try {
                web.evaluateJavascript("(function(){try{['conuse-adblock','conuse-unhook'].forEach(function(id){var s=document.getElementById(id);if(s&&s.parentNode)s.parentNode.removeChild(s);});}catch(e){}})();", null);
            } catch (Exception ignore) {
            }
        }
    }

    @Override
    public void destroy() {
        try {
            web.stopLoading();
            web.destroy();
        } catch (Exception ignore) {
        }
    }

    @Override
    public String engineName() {
        return "Android WebView";
    }
}

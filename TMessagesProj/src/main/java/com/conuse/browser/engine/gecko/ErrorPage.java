/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine.gecko;

import android.util.Base64;

import org.mozilla.geckoview.WebRequestError;
import org.telegram.ui.ActionBar.Theme;

import java.nio.charset.StandardCharsets;

/** The page shown when a site cannot be loaded (plain data: URL, follows light/dark theme). */
final class ErrorPage {

    private ErrorPage() {
    }

    static String html(String url, WebRequestError error) {
        String title, text;
        int category = error == null ? 0 : error.category;
        int code = error == null ? 0 : error.code;
        if (code == WebRequestError.ERROR_UNKNOWN_HOST) {
            title = "Site not found";
            text = "Check the address, or your internet connection.";
        } else if (code == WebRequestError.ERROR_OFFLINE || code == WebRequestError.ERROR_NET_INTERRUPT || code == WebRequestError.ERROR_CONNECTION_REFUSED
                || code == WebRequestError.ERROR_NET_TIMEOUT || code == WebRequestError.ERROR_NET_RESET) {
            title = "Can't connect";
            text = "The site did not answer. Check your connection and try again.";
        } else if (category == WebRequestError.ERROR_CATEGORY_SECURITY) {
            title = "Connection not secure";
            text = "This site's security certificate is not valid, so Conuse stopped loading it.";
        } else if (category == WebRequestError.ERROR_CATEGORY_SAFEBROWSING) {
            title = "Dangerous site blocked";
            text = "This site is reported for malware or phishing.";
        } else {
            title = "Page can't be loaded";
            text = "Error " + code + ".";
        }
        boolean dark = Theme.isCurrentThemeDark();
        String bg = dark ? "#16181c" : "#ffffff", fg = dark ? "#e6e6e6" : "#1b1b1b";
        String safeUrl = url == null ? "" : url.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
        String page = "<!DOCTYPE html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>" + title + "</title><style>body{background:" + bg + ";color:" + fg + ";font:16px sans-serif;margin:0;padding:15vh 24px;text-align:center}"
                + "h1{font-size:22px}p{opacity:.8}code{word-break:break-all;opacity:.6;font-size:13px}"
                + "button{margin-top:20px;padding:10px 22px;border-radius:20px;border:0;background:#3390ec;color:#fff;font-size:15px}</style></head>"
                + "<body><h1>" + title + "</h1><p>" + text + "</p><code>" + safeUrl + "</code><br>"
                + "<button onclick='location.reload()'>Try again</button></body></html>";
        return "data:text/html;base64," + Base64.encodeToString(page.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }
}

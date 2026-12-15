/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ext;

/** Plain-language names for WebExtension permissions (install prompt and extension details). */
final class Permissions {

    private Permissions() {
    }

    static String describe(String p) {
        if (p == null) return "";
        switch (p) {
            case "tabs":
                return "See your open tabs";
            case "activeTab":
                return "Use the page you are on when you tap it";
            case "storage":
            case "unlimitedStorage":
                return "Store its own data";
            case "cookies":
                return "Read and change cookies";
            case "webRequest":
            case "webRequestBlocking":
            case "declarativeNetRequest":
            case "declarativeNetRequestWithHostAccess":
                return "Block or change network requests";
            case "webNavigation":
                return "See which pages you visit";
            case "history":
                return "Read your browsing history";
            case "bookmarks":
                return "Read and change bookmarks";
            case "downloads":
                return "Download files";
            case "notifications":
                return "Show notifications";
            case "clipboardWrite":
                return "Write to the clipboard";
            case "clipboardRead":
                return "Read the clipboard";
            case "privacy":
                return "Change privacy settings";
            case "dns":
                return "Look up website addresses";
            case "menus":
            case "contextMenus":
                return "Add items to the long-press menu";
            case "scripting":
                return "Run scripts on pages";
            case "alarms":
                return "Run tasks on a schedule";
            case "nativeMessaging":
                return "Talk to other apps";
            case "geolocation":
                return "Know your location";
            case "browsingData":
                return "Clear browsing data";
            case "management":
                return "Manage other extensions";
            case "proxy":
                return "Control the proxy (all traffic)";
            default:
                return p;
        }
    }
}

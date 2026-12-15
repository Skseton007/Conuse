/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.links;

/**
 * The ONE place for Conuse's public links. Change a link here and every button, the share text and
 * the in-app updater follow.
 */
public final class ConuseLinks {

    private ConuseLinks() {
    }

    /** GitHub repository "owner/name". Source of truth for in-app updates (its GitHub Releases). */
    public static final String GITHUB_REPO = "Skseton007/Conuse";

    /** Course Store button (top bar + Settings). */
    public static final String COURSE_STORE_URL = "https://linktr.ee/coren0078";

    /** Where people download Conuse (always the newest release). */
    public static final String RELEASES_URL = "https://github.com/" + GITHUB_REPO + "/releases/latest";

    /** Text of the Share button (top bar + Settings): short message + download link. */
    public static final String SHARE_MESSAGE = "Conuse — a free, open-source Telegram app for Android: AI auto-reply, "
            + "a built-in browser, CRM, scheduler and many accounts in one app.\n\nDownload: " + RELEASES_URL;
}

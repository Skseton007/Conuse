/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.forward;

/** The "Forwarded from" tag: off unless the owner turns it on for a forward. */
public final class ForwardTag {

    private ForwardTag() {
    }

    /** Telegram's "drop the author" switch as the screens start with it. */
    public static boolean hide() {
        return true;
    }
}

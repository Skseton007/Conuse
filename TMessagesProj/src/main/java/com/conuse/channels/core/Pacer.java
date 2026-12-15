/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.core;

import java.util.Random;

/**
 * Keeps bulk jobs slow and safe: a base gap between actions with a little jitter, obeys Telegram's
 * FLOOD_WAIT_n / SLOWMODE_WAIT_n errors, and slows down for the rest of the job after one.
 * Pure Java, unit-tested.
 */
public final class Pacer {

    /** Error class of a failed Telegram request. */
    public enum Kind { NONE, FLOOD_WAIT, NETWORK, FATAL, FAILED }

    public static final long MIN_GAP_MS = 800;
    public static final long MAX_GAP_MS = 15_000;
    /** Longest flood wait the job sits out by itself; longer = pause the job. */
    public static final long MAX_AUTO_WAIT_MS = 15 * 60_000L;

    private long gapMs;
    private final Random random;

    public Pacer(long baseGapMs, long seed) {
        this.gapMs = Math.max(MIN_GAP_MS, baseGapMs);
        this.random = new Random(seed);
    }

    public long gapMs() {
        return gapMs;
    }

    /** Pause before the next action: base gap plus up to 30% jitter. */
    public long nextDelay() {
        return gapMs + (long) (random.nextDouble() * gapMs * 0.3);
    }

    /** After a flood wait: wait what Telegram asked plus 2 s, and make every later gap 50% longer. */
    public long onFloodWait(int seconds) {
        gapMs = Math.min(MAX_GAP_MS, gapMs + gapMs / 2);
        return seconds * 1000L + 2000L;
    }

    /** Seconds from FLOOD_WAIT_n, FLOOD_PREMIUM_WAIT_n or SLOWMODE_WAIT_n, else -1. */
    public static int floodSeconds(String error) {
        if (error == null) {
            return -1;
        }
        String[] prefixes = {"FLOOD_WAIT_", "FLOOD_PREMIUM_WAIT_", "SLOWMODE_WAIT_", "FLOOD_TEST_PHONE_WAIT_"};
        for (String p : prefixes) {
            if (error.startsWith(p)) {
                try {
                    return Integer.parseInt(error.substring(p.length()));
                } catch (NumberFormatException e) {
                    return 30;
                }
            }
        }
        return -1;
    }

    /** Sort an error into what the job should do with it. */
    public static Kind classify(int code, String error) {
        if (error == null && code == 0) {
            return Kind.NONE;
        }
        if (floodSeconds(error) >= 0) {
            return Kind.FLOOD_WAIT;
        }
        if (code == -1000 || code == -500 || code == 500 || "RPC_CALL_FAIL".equals(error) || "TIMEOUT".equals(error)) {
            return Kind.NETWORK;
        }
        if (error != null && (error.equals("CHAT_ADMIN_REQUIRED") || error.equals("CHANNEL_PRIVATE")
                || error.equals("CHAT_WRITE_FORBIDDEN") || error.equals("CHAT_FORWARDS_RESTRICTED")
                || error.equals("USER_BANNED_IN_CHANNEL") || error.equals("AUTH_KEY_UNREGISTERED")
                || error.equals("SESSION_REVOKED") || error.equals("BOT_INVALID"))) {
            return Kind.FATAL;
        }
        return Kind.FAILED;
    }

    /** A short, plain explanation of a Telegram error for the report. */
    public static String explain(String error) {
        if (error == null) {
            return "Unknown error";
        }
        switch (error) {
            case "MESSAGE_NOT_MODIFIED":
                return "Already up to date";
            case "MESSAGE_EDIT_TIME_EXPIRED":
                return "Too old to edit (Telegram's edit time limit)";
            case "MESSAGE_ID_INVALID":
                return "Post can't be edited (deleted, forwarded or not yours)";
            case "MESSAGE_TOO_LONG":
            case "MEDIA_CAPTION_TOO_LONG":
                return "Text would be longer than Telegram allows";
            case "CHAT_ADMIN_REQUIRED":
                return "You are not an admin with this right";
            case "CHAT_NOT_MODIFIED":
            case "CHAT_ABOUT_NOT_MODIFIED":
            case "CHAT_TITLE_NOT_MODIFIED":
                return "Already the same";
            case "CHAT_FORWARDS_RESTRICTED":
                return "Source chat blocks copying (protected content)";
            case "CHANNEL_PRIVATE":
                return "No access to this chat any more";
            case "CHAT_WRITE_FORBIDDEN":
                return "You can't post in this chat";
            case "PHOTO_CROP_SIZE_SMALL":
            case "PHOTO_INVALID":
                return "Photo not accepted";
            case "FILE_PART_MISSING":
            case "FILE_PARTS_INVALID":
                return "Photo upload expired, pick it again";
            case "BOT_INVALID":
                return "Not your bot";
            default:
                if (error.startsWith("FLOOD_WAIT_")) {
                    return "Telegram asked to slow down (" + error.substring(11) + " s)";
                }
                return error;
        }
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

import java.util.List;
import java.util.Set;

/**
 * Pure: decides, from the chat's newest messages fetched fresh from Telegram right before a
 * reminder goes out, whether the reminder may still be sent.
 * <ul>
 * <li>the person wrote after the cycle started → {@link #REPLIED} (no reminder, cycle ends);</li>
 * <li>the owner wrote after the cycle started (from this phone, Telegram Desktop or another phone)
 * and it was not one of Conuse's own automatic messages → {@link #OWNER_WROTE}: no reminder, the
 * cycle restarts from that message;</li>
 * <li>otherwise → {@link #SEND}.</li>
 * </ul>
 */
public final class FreshCheck {

    public static final int SEND = 0;
    public static final int REPLIED = 1;
    public static final int OWNER_WROTE = 2;

    /** Owner messages this close to the cycle start are the start message itself. */
    public static final long SAME_MESSAGE_MS = 2_000;
    /** An outgoing message whose time and text match a Conuse send within this window is ours. */
    public static final long OUR_SEND_WINDOW_MS = 120_000;

    public static final class Msg {
        public final int id;
        public final boolean out;
        public final long dateMs;
        public final String text;

        public Msg(int id, boolean out, long dateMs, String text) {
            this.id = id;
            this.out = out;
            this.dateMs = dateMs;
            this.text = text == null ? "" : text;
        }
    }

    /** One message Conuse sent to this person (reminder, bulk, welcome, busy reply). */
    public static final class OurSend {
        public final int msgId;
        public final long sentMs;
        public final String text;

        public OurSend(int msgId, long sentMs, String text) {
            this.msgId = msgId;
            this.sentMs = sentMs;
            this.text = text == null ? "" : text;
        }
    }

    public static final class Result {
        public final int action;
        /** Newest message date that decided it (REPLIED / OWNER_WROTE), else 0. */
        public final long dateMs;

        Result(int action, long dateMs) {
            this.action = action;
            this.dateMs = dateMs;
        }
    }

    private FreshCheck() {
    }

    public static Result decide(List<Msg> newest, long anchorMs, Set<Integer> ourIds, List<OurSend> ours) {
        long lastIn = 0;
        long lastOwner = 0;
        if (newest != null) {
            for (Msg m : newest) {
                if (m == null) {
                    continue;
                }
                if (!m.out) {
                    if (m.dateMs > anchorMs) {
                        lastIn = Math.max(lastIn, m.dateMs);
                    }
                } else if (m.dateMs > anchorMs + SAME_MESSAGE_MS && !isOurs(m, ourIds, ours)) {
                    lastOwner = Math.max(lastOwner, m.dateMs);
                }
            }
        }
        if (lastIn > 0 && lastIn >= lastOwner) {
            return new Result(REPLIED, lastIn);
        }
        if (lastOwner > 0) {
            return new Result(OWNER_WROTE, lastOwner);
        }
        return new Result(SEND, 0);
    }

    static boolean isOurs(Msg m, Set<Integer> ourIds, List<OurSend> ours) {
        if (ourIds != null && ourIds.contains(m.id)) {
            return true;
        }
        if (ours != null) {
            for (OurSend o : ours) {
                if (o.msgId != 0 && o.msgId == m.id) {
                    return true;
                }
                if (Math.abs(o.sentMs - m.dateMs) <= OUR_SEND_WINDOW_MS && o.text.trim().equals(m.text.trim())) {
                    return true;
                }
            }
        }
        return false;
    }
}

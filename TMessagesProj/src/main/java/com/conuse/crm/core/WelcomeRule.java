/*
 * Conuse - unofficial Telegram client. GPL v2 or later.
 */
package com.conuse.crm.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Who gets the welcome message (pure logic, unit-tested). The owner's rule (2026-12-23): everybody
 * who writes for the first time, and everybody who writes again after a week without a message.
 *
 * <p>The person's "visit" starts with their first message after {@link #SILENCE_MS} without one. The
 * welcome is due once per visit, however late Conuse hears of it (offline, chat read on another
 * device, failed check): it is judged from the chat on the server, not from one incoming event.
 */
public final class WelcomeRule {

    public static final long DAY_MS = 86_400_000L;
    public static final long SILENCE_MS = 7 * DAY_MS;

    /** First message ever / first one after a week of silence. */
    public static final int FIRST = 1, AGAIN = 2;
    /** Not due: already welcomed, the owner answered by himself, the message is gone. */
    public static final int ALREADY = 3, ANSWERED = 4, GONE = 5;

    private static final long[] WAIT = {5_000L, 20_000L, 60_000L, 180_000L, 600_000L, 1_800_000L, 3_600_000L};
    /** After this long a welcome makes no sense any more. */
    public static final long GIVE_UP_MS = 3 * DAY_MS;

    private WelcomeRule() {
    }

    public static boolean due(int result) {
        return result == FIRST || result == AGAIN;
    }

    /** Pause before try number {@code tries + 1}. */
    public static long wait(int tries) {
        return WAIT[Math.max(0, Math.min(WAIT.length - 1, tries))];
    }

    /**
     * @param page        the newest messages of the chat, any order, without service notices
     * @param wholeChat   the page holds the whole chat
     * @param lastWelcome when the last welcome went out (0 = never)
     * @param ours        what Conuse sent by itself: no answer of the owner
     * @param welcomeText today's welcome text: finds a welcome that arrived without a confirmation
     */
    public static int decide(List<FreshCheck.Msg> page, boolean wholeChat, long lastWelcome,
                             List<FreshCheck.OurSend> ours, String welcomeText) {
        List<FreshCheck.Msg> all = new ArrayList<>();
        if (page != null) {
            for (FreshCheck.Msg m : page) {
                if (m != null) {
                    all.add(m);
                }
            }
        }
        Collections.sort(all, (a, b) -> a.dateMs != b.dateMs ? Long.compare(a.dateMs, b.dateMs) : Integer.compare(a.id, b.id));
        int start = -1; // the visit's first message
        boolean silenceBefore = false;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).out) {
                continue;
            }
            if (start >= 0 && all.get(start).dateMs - all.get(i).dateMs >= SILENCE_MS) {
                silenceBefore = true;
                break;
            }
            start = i;
        }
        if (start < 0) {
            return GONE;
        }
        long from = all.get(start).dateMs;
        boolean startKnown = silenceBefore || wholeChat || from - all.get(0).dateMs >= SILENCE_MS;
        if (lastWelcome > 0 && lastWelcome >= from - 60_000L) {
            return ALREADY;
        }
        String welcome = welcomeText == null ? "" : welcomeText.trim();
        for (int i = startKnown ? start + 1 : 0; i < all.size(); i++) {
            FreshCheck.Msg m = all.get(i);
            if (!m.out) {
                continue;
            }
            if (!welcome.isEmpty() && m.text.trim().equals(welcome)) {
                return ALREADY;
            }
            if (!FreshCheck.isOurs(m, null, ours)) {
                return ANSWERED; // the two are talking: a welcome in the middle would be odd
            }
        }
        return wholeChat && !silenceBefore ? FIRST : AGAIN;
    }
}

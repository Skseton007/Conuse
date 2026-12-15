/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the AI may remember about one user: at most the last 3 question-and-answer pairs, and only
 * pairs from the last hour. After an hour of silence the conversation starts fresh.
 */
public final class MemoryWindow {

    public static final long WINDOW_MS = 60L * 60L * 1000L;
    public static final int MAX_TURNS = 3;

    public static final class Turn {
        public final String question;
        public final String answer;
        public final long time;

        public Turn(String question, String answer, long time) {
            this.question = question == null ? "" : question;
            this.answer = answer == null ? "" : answer;
            this.time = time;
        }
    }

    private MemoryWindow() {
    }

    /** Turns the AI may see now, oldest first. */
    public static List<Turn> visible(List<Turn> all, long now) {
        if (all == null || all.isEmpty()) {
            return new ArrayList<>();
        }
        List<Turn> out = new ArrayList<>();
        for (int i = all.size() - 1; i >= 0 && out.size() < MAX_TURNS; i--) {
            Turn t = all.get(i);
            if (now - t.time > WINDOW_MS) {
                break; // older turns are older still
            }
            out.add(t);
        }
        Collections.reverse(out);
        return out;
    }

    /** Adds a turn and drops everything that can never become visible again. */
    public static List<Turn> append(List<Turn> all, Turn turn) {
        List<Turn> list = new ArrayList<>(all == null ? new ArrayList<>() : all);
        list.add(turn);
        return visible(list, turn.time);
    }
}

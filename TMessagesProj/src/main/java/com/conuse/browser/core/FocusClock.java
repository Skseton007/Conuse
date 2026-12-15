/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

/** Daily focus-time bookkeeping (pure): used seconds and extensions, reset when the day changes. */
public final class FocusClock {

    public String day = "";
    public long usedSeconds;
    public long extraSeconds;

    public void roll(String today) {
        if (!today.equals(day)) {
            day = today;
            usedSeconds = 0;
            extraSeconds = 0;
        }
    }

    /** Adds time; true when the limit (0 = off) is now used up. */
    public boolean add(String today, long seconds, int limitMinutes) {
        roll(today);
        usedSeconds += seconds;
        return isOver(limitMinutes);
    }

    public boolean isOver(int limitMinutes) {
        return limitMinutes > 0 && usedSeconds >= limitMinutes * 60L + extraSeconds;
    }

    /** "5 more minutes" counted from now, even when the limit was lowered below what is already used. */
    public void extend(int minutes, int limitMinutes) {
        long limit = limitMinutes * 60L;
        extraSeconds = Math.max(extraSeconds, usedSeconds - limit) + minutes * 60L;
    }
}

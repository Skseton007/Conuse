/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the Update page and the badge show, from the list of releases and the installed version.
 * Pure (unit-tested).
 *
 * Rollback: Android never installs a smaller versionCode over a bigger one. So going back = a
 * "rollback release": the old, stable code rebuilt with a NEW, higher versionCode and flagged
 * rollback in its meta line. It is never offered as a normal update (no badge); the Update page
 * offers it as "Install previous stable build".
 */
public final class UpdatePlan {

    public static final int PREVIOUS_SHOWN = 5;

    /** Newest normal (stable, not rollback) release, or null. */
    public final Release latest;
    /** latest is newer than the installed build. */
    public final boolean available;
    /** available, and the user did not hide the badge for this version. */
    public final boolean badge;
    /** Newest rollback release that can be installed over this build, or null. */
    public final Release rollback;
    /** Older normal releases, newest first (at most {@link #PREVIOUS_SHOWN}). */
    public final List<Release> previous;

    private UpdatePlan(Release latest, boolean available, boolean badge, Release rollback, List<Release> previous) {
        this.latest = latest;
        this.available = available;
        this.badge = badge;
        this.rollback = rollback;
        this.previous = previous;
    }

    public static UpdatePlan of(List<Release> releases, int installedCode, int dismissedCode) {
        List<Release> stable = new ArrayList<>();
        Release rollback = null;
        if (releases != null) {
            for (Release r : releases) {
                if (r.isStable()) {
                    stable.add(r);
                } else if (r.rollback && !r.draft && !r.prerelease && r.versionCode > installedCode
                        && (rollback == null || r.versionCode > rollback.versionCode)) {
                    rollback = r;
                }
            }
        }
        Collections.sort(stable, (a, b) -> Integer.compare(b.versionCode, a.versionCode));
        Release latest = stable.isEmpty() ? null : stable.get(0);
        boolean available = latest != null && latest.versionCode > installedCode;
        boolean badge = available && latest.versionCode != dismissedCode;
        List<Release> previous = new ArrayList<>();
        for (int i = 1; i < stable.size() && previous.size() < PREVIOUS_SHOWN; i++) {
            previous.add(stable.get(i));
        }
        return new UpdatePlan(latest, available, badge, rollback, previous);
    }

    /** The release matching an installed versionCode (for "What's New"), or null. */
    public static Release byCode(List<Release> releases, int versionCode) {
        if (releases != null) {
            for (Release r : releases) {
                if (r.versionCode == versionCode && !r.draft) {
                    return r;
                }
            }
        }
        return null;
    }
}

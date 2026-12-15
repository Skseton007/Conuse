/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update.core;

import java.util.ArrayList;
import java.util.List;

/** One GitHub Release of Conuse, as the in-app updater sees it. Pure data (unit-tested). */
public final class Release {

    public String tag = "";
    public String title = "";
    /** Release notes ("What's New") without the hidden conuse-meta line. */
    public String notes = "";
    public String htmlUrl = "";
    public String publishedAt = "";
    public boolean draft;
    public boolean prerelease;

    /** From the hidden meta line. 0 = no meta: the updater ignores the release. */
    public int versionCode;
    public String versionName = "";
    /** A "rollback release": older, stable code rebuilt with a NEW, higher versionCode. */
    public boolean rollback;
    /** For a rollback release: the version whose code it carries (e.g. "1.0.0"). */
    public String rollbackOf = "";

    public final List<Asset> assets = new ArrayList<>();

    public static final class Asset {
        public String name = "";
        public String url = "";
        public long size;
        /** Lower-case hex, "" when unknown. */
        public String sha256 = "";
    }

    /** True for a normal, published release the updater may offer as "the latest". */
    public boolean isStable() {
        return !draft && !prerelease && !rollback && versionCode > 0;
    }

    /** The APK of one build type (Low-End / High-End / Universal), or null. */
    public Asset apk(Variant variant) {
        for (Asset a : assets) {
            if (variant.matches(a.name)) {
                return a;
            }
        }
        return null;
    }

    public String label() {
        return versionName.isEmpty() ? tag : versionName;
    }
}

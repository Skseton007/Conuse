/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.battery;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.StatsController;

/**
 * "Save mobile data" (2026-12-23): Settings, Conuse, Battery and data. Off by default.
 *
 * On, and only while the phone is on mobile data: Telegram's own "Low" auto-download preset decides what is
 * downloaded by itself, videos and GIFs wait for a tap, YouTube in the browser stays at 480p or less unless a
 * quality is picked by hand. The user's own auto-download settings are never changed.
 */
public final class DataSaver {

    private static final String PREFS = "conuse_battery";
    private static final String KEY_ON = "data_saver";
    /** Lists ask while drawing: the network is looked up at most this often. */
    private static final long NETWORK_TTL_MS = 3_000;

    private static volatile Boolean on;
    private static volatile boolean mobile;
    private static volatile long mobileAt;

    private DataSaver() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The user's switch. */
    public static boolean isOn() {
        Boolean b = on;
        if (b == null) {
            on = b = prefs().getBoolean(KEY_ON, false);
        }
        return b;
    }

    public static void setOn(boolean value) {
        on = value;
        prefs().edit().putBoolean(KEY_ON, value).apply();
    }

    /** Switch on and the phone uses mobile data now (a metered Wi-Fi such as a hotspot counts as mobile). */
    public static boolean active() {
        if (!isOn()) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (mobileAt == 0 || now - mobileAt > NETWORK_TTL_MS) {
            mobile = ApplicationLoader.getAutodownloadNetworkType() != StatsController.TYPE_WIFI;
            mobileAt = now;
        }
        return mobile;
    }
}

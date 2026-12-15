/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.transfer;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.tgnet.ConnectionsManager;

/**
 * "Parallel connections" setting for downloads and uploads.
 *
 * Telegram already splits every file into parts. Upstream sends those parts over 2 connections
 * (downloads) or 4 (uploads) for normal accounts, and 8 for Premium. Conuse lets the user pick
 * 2..12 (default 6). The native layer has 12 download and 12 upload connections per data centre
 * (tgnet/Defines.h), so the value is always clamped to {@link #MAX}.
 *
 * Honest limit: Telegram's servers cap the speed of non-Premium accounts. More connections make
 * transfers faster up to that cap, but cannot match Premium. Nothing here fakes Premium.
 */
public final class TransferSettings {

    public static final int MIN = 2;
    public static final int MAX = 12;
    public static final int DEFAULT = 6;

    private static final String PREFS = "conuse_transfer";
    private static final String KEY_PARALLEL = "parallel_connections";

    private static volatile int cached = -1;

    private TransferSettings() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int clamp(int value) {
        return Math.max(MIN, Math.min(MAX, value));
    }

    public static int getParallelConnections() {
        int value = cached;
        if (value < 0) {
            value = clamp(prefs().getInt(KEY_PARALLEL, DEFAULT));
            cached = value;
        }
        return value;
    }

    public static void setParallelConnections(int value) {
        value = clamp(value);
        cached = value;
        prefs().edit().putInt(KEY_PARALLEL, value).apply();
    }

    /** Connections one download spreads its parts over. Premium never gets fewer than upstream's 8. */
    public static int downloadConnections(boolean premium) {
        int n = getParallelConnections();
        return clamp(premium ? Math.max(n, ConnectionsManager.DownloadConnectionsCount) : n);
    }

    /** Bytes a download may have in flight. Upstream: 2 MB normal, 16 MB Premium. */
    public static int downloadByteBudget(boolean premium) {
        if (premium) {
            return 16 * 1024 * 1024;
        }
        return Math.max(2 * 1024 * 1024, getParallelConnections() * 512 * 1024);
    }

    /** Connections one upload spreads its parts over. Upstream: 4 normal, 8 Premium. */
    public static int uploadConnections(boolean premium) {
        int n = getParallelConnections();
        return clamp(premium ? Math.max(n, ConnectionsManager.UploadConnectionsCountPremium) : n);
    }

    /** One logcat line per big download start (no file names): what the setting turned into. */
    public static void logStart(int connections, int maxRequests, int chunkSize, boolean byteBudget) {
        android.util.Log.i("ConuseTransfer", "download start: setting=" + getParallelConnections() + " connections=" + connections
                + " requestsInFlight=" + maxRequests + " chunkKB=" + (chunkSize / 1024) + " byteBudget=" + byteBudget);
    }

    /** Connection index for the n-th request. Upstream used a bit mask that only works for powers of two. */
    public static int connectionIndex(int requestNumber, int connections) {
        if (connections <= 0) {
            return 0;
        }
        int index = requestNumber % connections;
        return index < 0 ? index + connections : index; // Math.floorMod needs API 24; minSdk is 23
    }
}

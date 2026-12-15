/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update.core;

import java.util.Locale;

/**
 * The three release APKs. File names carry the tag: Conuse-LowEnd-v1.0.0.apk, Conuse-HighEnd-v1.0.0.apk,
 * Conuse-Universal-v1.0.0.apk. Pure (unit-tested).
 */
public enum Variant {
    /** 32-bit ARM (armeabi-v7a): low RAM, older and budget phones. */
    LOW_END("LowEnd", "Low-End"),
    /** 64-bit ARM (arm64-v8a): most phones from the last years, flagships. */
    HIGH_END("HighEnd", "High-End"),
    /** Every CPU type in one (bigger) file. */
    UNIVERSAL("Universal", "Universal");

    public static final String ARM64 = "arm64-v8a";
    public static final String ARM32 = "armeabi-v7a";
    /** Phones with less RAM than this get the 32-bit build when they can run it. */
    public static final long LOW_RAM_BYTES = 4L * 1024 * 1024 * 1024 - 512L * 1024 * 1024; // "4 GB" phones report ~3.6 GB

    public final String fileTag;
    public final String label;

    Variant(String fileTag, String label) {
        this.fileTag = fileTag;
        this.label = label;
    }

    public boolean matches(String assetName) {
        if (assetName == null) {
            return false;
        }
        String n = assetName.toLowerCase(Locale.US);
        return n.endsWith(".apk") && n.contains("-" + fileTag.toLowerCase(Locale.US));
    }

    /** Can this phone run this APK? abis = Build.SUPPORTED_ABIS. */
    public boolean canRun(String[] abis) {
        switch (this) {
            case LOW_END:
                return has(abis, ARM32);
            case HIGH_END:
                return has(abis, ARM64);
            default:
                return true;
        }
    }

    /**
     * Automatic choice: 64-bit ARM phones get High-End, unless they have little RAM and can also run
     * 32-bit apps (then Low-End uses less memory). 32-bit-only ARM phones get Low-End. Everything else
     * (x86 emulators, Chromebooks) gets Universal.
     */
    public static Variant choose(String[] abis, long ramBytes) {
        boolean arm64 = has(abis, ARM64);
        boolean arm32 = has(abis, ARM32);
        if (arm64 && (ramBytes <= 0 || ramBytes >= LOW_RAM_BYTES || !arm32)) {
            return HIGH_END;
        }
        if (arm32) {
            return LOW_END;
        }
        return UNIVERSAL;
    }

    public static Variant fromKey(String key) {
        if (key != null) {
            for (Variant v : values()) {
                if (v.name().equals(key)) {
                    return v;
                }
            }
        }
        return null;
    }

    private static boolean has(String[] abis, String abi) {
        if (abis != null) {
            for (String a : abis) {
                if (abi.equals(a)) {
                    return true;
                }
            }
        }
        return false;
    }
}

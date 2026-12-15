/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.media;

import android.content.Context;

import org.telegram.messenger.ApplicationLoader;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Small event log for background playback (who paused the video: the page, the system's media
 * buttons, the notification, the app). Only event names, never titles, addresses or page data.
 * File: Android/data/<package>/files/conuse_media.log (readable over USB), kept under 128 KB.
 */
public final class MediaLog {

    private static final long MAX = 128 * 1024;
    private static final SimpleDateFormat TIME = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);

    private MediaLog() {
    }

    public static synchronized void add(String event) {
        try {
            Context c = ApplicationLoader.applicationContext;
            File dir = c.getExternalFilesDir(null);
            if (dir == null) return;
            File f = new File(dir, "conuse_media.log");
            if (f.length() > MAX) {
                File old = new File(dir, "conuse_media.old.log");
                old.delete();
                f.renameTo(old);
            }
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(TIME.format(new Date()) + " " + event + "\n");
            }
        } catch (Throwable ignore) {
        }
    }
}

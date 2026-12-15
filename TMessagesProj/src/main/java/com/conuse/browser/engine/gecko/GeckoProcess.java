/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine.gecko;

import android.app.Application;
import android.os.Build;

import java.io.FileInputStream;

/**
 * GeckoView runs pages, the GPU and crash reporting in child processes of this app
 * (":sandboxed_tab…", ":gpu…", ":crashhelper…", ":media…", ":utility…", ":socket…"). Android
 * starts the Application class in each of them, so ApplicationLoader asks here and skips the
 * whole Telegram client there.
 */
public final class GeckoProcess {

    private static final String[] CHILDREN = {"tab", "sandboxed", "gpu", "crashhelper", "media", "utility", "socket", "isolated", "rdd", "ipdl"};
    private static Boolean child;

    private GeckoProcess() {
    }

    public static boolean isGeckoChild() {
        if (child == null) {
            String name = processName();
            boolean c = false;
            int colon = name == null ? -1 : name.indexOf(':');
            if (colon >= 0) {
                String suffix = name.substring(colon + 1);
                for (String p : CHILDREN) {
                    if (suffix.startsWith(p)) {
                        c = true;
                        break;
                    }
                }
            }
            child = c;
        }
        return child;
    }

    private static String processName() {
        if (Build.VERSION.SDK_INT >= 28) {
            return Application.getProcessName();
        }
        try (FileInputStream in = new FileInputStream("/proc/self/cmdline")) {
            byte[] buf = new byte[256];
            int n = in.read(buf);
            int end = 0;
            while (end < n && buf[end] != 0) end++;
            return new String(buf, 0, end);
        } catch (Exception e) {
            return null;
        }
    }
}

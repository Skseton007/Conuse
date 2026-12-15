/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import com.conuse.browser.core.UrlInput;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Site icons for the new-tab page, tab grid and home-screen shortcuts. The helper extension reports
 * each page's best icon URL; the icon is downloaded once per site into {@code files/conuse/icons}.
 * Sites without an icon get a coloured letter.
 */
public final class SiteIcons {

    private static final String PREFS = "conuse_browser_icons";

    public interface Loaded {
        void onIcon(Bitmap bitmap);
    }

    private SiteIcons() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static File file(String host) {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "conuse/icons");
        dir.mkdirs();
        return new File(dir, Integer.toHexString(host.hashCode()) + ".png");
    }

    /** Called with a page's icon URL; downloads it the first time (or when it changed). */
    static void remember(String pageUrl, String iconUrl) {
        String host = UrlInput.host(pageUrl);
        if (host.isEmpty() || iconUrl == null || !iconUrl.startsWith("http")) {
            return;
        }
        if (iconUrl.equals(prefs().getString(host, null)) && file(host).exists()) {
            return;
        }
        prefs().edit().putString(host, iconUrl).apply();
        Utilities.globalQueue.postRunnable(() -> download(host, iconUrl));
    }

    private static void download(String host, String iconUrl) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(iconUrl).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            Bitmap b;
            try (InputStream in = c.getInputStream()) {
                b = BitmapFactory.decodeStream(in);
            }
            if (b == null) {
                return;
            }
            try (FileOutputStream out = new FileOutputStream(file(host))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (Exception ignore) {
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** The saved icon for a site, or null. Reads a small file: call off the main thread when many. */
    public static Bitmap get(String url) {
        String host = UrlInput.host(url);
        if (host.isEmpty()) return null;
        File f = file(host);
        return f.exists() ? BitmapFactory.decodeFile(f.getAbsolutePath()) : null;
    }

    public static void load(String url, Loaded done) {
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap b = get(url);
            AndroidUtilities.runOnUIThread(() -> done.onIcon(b));
        });
    }

    /** A round coloured tile with the site's first letter. */
    public static Bitmap letter(String url, String title, int sizeDp) {
        String host = UrlInput.host(url);
        String name = host.startsWith("www.") ? host.substring(4) : host;
        String ch = title != null && !title.trim().isEmpty() ? title.trim().substring(0, 1) : !name.isEmpty() ? name.substring(0, 1) : "?";
        int[] colors = {0xffe57373, 0xfff06292, 0xffba68c8, 0xff7986cb, 0xff4fc3f7, 0xff4db6ac, 0xff81c784, 0xffffb74d, 0xffa1887f, 0xff90a4ae};
        int size = dp(sizeDp);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colors[Math.abs(name.hashCode()) % colors.length]);
        cv.drawCircle(size / 2f, size / 2f, size / 2f, p);
        p.setColor(0xffffffff);
        p.setTextSize(size * 0.45f);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        cv.drawText(ch.toUpperCase(Locale.ROOT), size / 2f, size / 2f - (fm.ascent + fm.descent) / 2, p);
        return b;
    }
}

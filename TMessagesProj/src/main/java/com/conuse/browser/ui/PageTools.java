/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import com.conuse.browser.core.UrlInput;
import com.conuse.browser.engine.BrowserEngine;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Save as PDF (to Downloads/Conuse or share), print, and add-to-home-screen shortcuts. */
final class PageTools {

    private PageTools() {
    }

    private static String safeName(BrowserEngine e) {
        String t = TextUtils.isEmpty(e.title()) ? UrlInput.host(e.url()) : e.title();
        t = t.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", " ").trim();
        if (t.length() > 80) t = t.substring(0, 80);
        return t.isEmpty() ? "page" : t;
    }

    /** Renders the page to a PDF in the cache folder. */
    private static void renderPdf(Context c, BrowserEngine e, BrowserEngine.Result<File> result) {
        // a long page can take a minute: show that something is happening, and let the user give up
        boolean[] cancelled = new boolean[1];
        boolean[] finished = new boolean[1];
        AlertDialog spinner = null;
        if (c instanceof android.app.Activity) {
            spinner = new AlertDialog(c, AlertDialog.ALERT_TYPE_SPINNER);
            spinner.setCanCancel(true);
            // Back closes Telegram's dialog with dismiss, not cancel
            spinner.setOnDismissListener(d -> {
                if (!finished[0]) cancelled[0] = true;
            });
            spinner.show();
        } else {
            Toast.makeText(c, "Making PDF…", Toast.LENGTH_SHORT).show();
        }
        AlertDialog wait = spinner;
        BrowserEngine.Result<File> done = f -> {
            finished[0] = true;
            if (wait != null) {
                try {
                    wait.dismiss();
                } catch (Exception ignore) {
                }
            }
            if (!cancelled[0]) result.done(f);
        };
        e.savePdf(in -> {
            if (in == null) {
                done.done(null);
                return;
            }
            Utilities.globalQueue.postRunnable(() -> {
                File dir = new File(c.getCacheDir(), "conuse_pdf");
                dir.mkdirs();
                File f = new File(dir, safeName(e) + ".pdf");
                try (InputStream src = in; OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = src.read(buf)) > 0) out.write(buf, 0, n);
                } catch (Exception ex) {
                    FileLog.e(ex);
                    org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> done.done(null));
                    return;
                }
                org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> done.done(f));
            });
        });
    }

    static void savePdf(BrowserHostActivity a, BrowserEngine e) {
        renderPdf(a, e, f -> {
            if (f == null) {
                Toast.makeText(a, "Couldn't make a PDF of this page", Toast.LENGTH_SHORT).show();
                return;
            }
            new AlertDialog.Builder(a)
                    .setTitle("PDF ready")
                    .setMessage(f.getName())
                    .setPositiveButton("Save to Downloads", (d, w) -> saveToDownloads(a, f, "application/pdf"))
                    .setNegativeButton("Share", (d, w) -> shareFile(a, f, "application/pdf"))
                    .show();
        });
    }

    /** Copies a file into Downloads/Conuse (MediaStore on Android 10+). */
    static Uri saveToDownloads(Context c, File f, String mime) {
        try {
            Uri uri;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, f.getName());
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Conuse");
                uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new IllegalStateException("no uri");
                try (InputStream in = new FileInputStream(f); OutputStream out = c.getContentResolver().openOutputStream(uri)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Conuse");
                dir.mkdirs();
                File dst = new File(dir, f.getName());
                try (InputStream in = new FileInputStream(f); OutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                uri = Uri.fromFile(dst);
            }
            Toast.makeText(c, "Saved to Downloads/Conuse", Toast.LENGTH_SHORT).show();
            return uri;
        } catch (Exception ex) {
            FileLog.e(ex);
            Toast.makeText(c, "Couldn't save the file", Toast.LENGTH_SHORT).show();
            return null;
        }
    }

    static void shareFile(Context c, File f, String mime) {
        try {
            Uri uri = FileProvider.getUriForFile(c, ApplicationLoader.getApplicationId() + ".provider", f);
            Intent send = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            c.startActivity(Intent.createChooser(send, "Share PDF"));
        } catch (Exception ex) {
            FileLog.e(ex);
            Toast.makeText(c, "Couldn't share the file", Toast.LENGTH_SHORT).show();
        }
    }

    static void print(BrowserHostActivity a, BrowserEngine e) {
        renderPdf(a, e, f -> {
            if (f == null) {
                Toast.makeText(a, "Couldn't prepare the page for printing", Toast.LENGTH_SHORT).show();
                return;
            }
            PrintManager pm = (PrintManager) a.getSystemService(Context.PRINT_SERVICE);
            if (pm == null) return;
            pm.print(safeName(e), new PrintDocumentAdapter() {
                @Override
                public void onLayout(PrintAttributes oldA, PrintAttributes newA, CancellationSignal cancel, LayoutResultCallback cb, Bundle extras) {
                    if (cancel.isCanceled()) {
                        cb.onLayoutCancelled();
                        return;
                    }
                    cb.onLayoutFinished(new PrintDocumentInfo.Builder(f.getName()).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true);
                }

                @Override
                public void onWrite(PageRange[] pages, ParcelFileDescriptor dest, CancellationSignal cancel, WriteResultCallback cb) {
                    try (InputStream in = new FileInputStream(f); OutputStream out = new FileOutputStream(dest.getFileDescriptor())) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                    } catch (Exception ex) {
                        cb.onWriteFailed(ex.getMessage());
                    }
                }
            }, null);
        });
    }

    /** Pins a launcher shortcut that opens the page in Conuse's browser. */
    static void addToHome(BrowserHostActivity a, BrowserEngine e) {
        String url = e.url();
        String label = TextUtils.isEmpty(e.title()) ? UrlInput.host(url) : e.title();
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(a)) {
            Toast.makeText(a, "Your launcher doesn't support shortcuts", Toast.LENGTH_SHORT).show();
            return;
        }
        SiteIcons.load(url, icon -> {
            Bitmap b = icon != null ? icon : SiteIcons.letter(url, label, 48);
            Intent open = new Intent(a, BrowserHostActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url));
            ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(a, "web_" + Integer.toHexString(url.hashCode()))
                    .setShortLabel(label.length() > 24 ? label.substring(0, 24) : label)
                    .setLongLabel(label)
                    .setIcon(IconCompat.createWithBitmap(b))
                    .setIntent(open)
                    .build();
            ShortcutManagerCompat.requestPinShortcut(a, info, null);
        });
    }
}

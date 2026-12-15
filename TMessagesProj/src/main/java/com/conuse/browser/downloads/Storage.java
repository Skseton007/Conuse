/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import com.conuse.browser.core.FileNames;

import org.telegram.messenger.ApplicationLoader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Finished files go where other apps look for them, in a "Conuse" folder: pictures and videos into the
 * gallery album, music into Music, everything else into Download.
 */
final class Storage {

    private Storage() {
    }

    static File workDir() {
        Context c = ApplicationLoader.applicationContext;
        File base = c.getExternalFilesDir(null);
        File dir = new File(base != null ? base : c.getFilesDir(), "conuse_downloads");
        dir.mkdirs();
        return dir;
    }

    static String mimeFor(String name, String declared) {
        String ext = FileNames.extension(name);
        if (ext.equals("apk")) return "application/vnd.android.package-archive";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (m != null) return m;
        if (declared != null && declared.contains("/")) return declared.split(";")[0].trim();
        return "application/octet-stream";
    }

    static Uri publish(File file, String name, String mime) throws IOException {
        Context c = ApplicationLoader.applicationContext;
        String dir = mime.startsWith("image/") && !mime.contains("svg") ? Environment.DIRECTORY_PICTURES
                : mime.startsWith("video/") ? Environment.DIRECTORY_MOVIES
                : mime.startsWith("audio/") ? Environment.DIRECTORY_MUSIC : Environment.DIRECTORY_DOWNLOADS;
        if (Build.VERSION.SDK_INT >= 29) {
            Uri collection = dir.equals(Environment.DIRECTORY_PICTURES) ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    : dir.equals(Environment.DIRECTORY_MOVIES) ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : dir.equals(Environment.DIRECTORY_MUSIC) ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir + "/Conuse");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = c.getContentResolver().insert(collection, v);
            if (uri == null) throw new IOException("Android refused to create the file");
            try (InputStream in = new FileInputStream(file); OutputStream out = c.getContentResolver().openOutputStream(uri)) {
                copy(in, out);
            } catch (IOException e) {
                c.getContentResolver().delete(uri, null, null);
                throw e;
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            c.getContentResolver().update(uri, v, null, null);
            file.delete();
            return uri;
        }
        File target = new File(Environment.getExternalStoragePublicDirectory(dir), "Conuse");
        target.mkdirs();
        File out = new File(target, name);
        for (int i = 1; out.exists(); i++) {
            out = new File(target, i + "_" + name);
        }
        try (InputStream in = new FileInputStream(file); OutputStream o = new FileOutputStream(out)) {
            copy(in, o);
        }
        file.delete();
        MediaScannerConnection.scanFile(c, new String[]{out.getAbsolutePath()}, new String[]{mime}, null);
        return Uri.fromFile(out);
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[128 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }
}

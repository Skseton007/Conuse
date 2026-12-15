/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.conuse.browser.core.FileNames;
import com.conuse.browser.downloads.DownloadItem;
import com.conuse.browser.downloads.Downloads;
import com.conuse.browser.downloads.YouTube;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** Dialogs around downloading: start (with the app-file warning), open/install, share, page media, YouTube. */
public final class DownloadUi {

    public static final String COPYRIGHT = "Download only what you are allowed to. You are responsible for respecting copyright and the site's terms.";

    private DownloadUi() {
    }

    private static AlertDialog.Builder dialog(Activity a) {
        return new AlertDialog.Builder(a, org.telegram.ui.ActionBar.Theme.isCurrentThemeDark()
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    private static void toast(Activity a, String text) {
        Toast.makeText(a, text, Toast.LENGTH_LONG).show();
    }

    /** Android 9 and older need the storage permission before anything can be saved. */
    private static boolean mayWrite(Activity a) {
        if (Build.VERSION.SDK_INT >= 29 || Build.VERSION.SDK_INT < 23
                || a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        a.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 7402);
        toast(a, "Allow storage access, then download again");
        return false;
    }

    public static void start(Activity a, String url, String userAgent, String disposition, String mime, String referrer) {
        start(a, url, userAgent, disposition, mime, referrer, null);
    }

    /** {@code then} runs after the download started or the user said no. */
    public static void start(Activity a, String url, String userAgent, String disposition, String mime, String referrer, Runnable then) {
        Runnable after = then == null ? () -> { } : then;
        if (url == null || !(url.startsWith("http:") || url.startsWith("https:") || url.startsWith("data:"))) {
            toast(a, "This file only exists inside the page and can't be downloaded");
            after.run();
            return;
        }
        if (!mayWrite(a)) {
            after.run();
            return;
        }
        Runnable go = () -> {
            DownloadItem d = Downloads.file(url, userAgent, disposition, mime, referrer);
            toast(a, "Downloading " + d.name);
        };
        boolean apk = (mime != null && mime.contains("vnd.android.package-archive"))
                || (!url.startsWith("data:") && "apk".equals(FileNames.extension(FileNames.guess(url, disposition))));
        if (apk) {
            dialog(a).setTitle("This is an app file")
                    .setMessage("An app (APK) can read your data and harm your phone. Download it only if you trust this site.")
                    .setPositiveButton("Download", (d, w) -> go.run())
                    .setNegativeButton("Cancel", null)
                    .setOnDismissListener(d -> after.run())
                    .show();
        } else {
            go.run();
            after.run();
        }
    }

    private static Uri shareable(Activity a, DownloadItem d) {
        Uri u = Uri.parse(d.uri);
        if ("file".equals(u.getScheme())) {
            return FileProvider.getUriForFile(a, ApplicationLoader.getApplicationId() + ".provider", new File(u.getPath()));
        }
        return u;
    }

    private static String type(Activity a, DownloadItem d, Uri u) {
        if (d.name.toLowerCase().endsWith(".apk")) return "application/vnd.android.package-archive";
        String t = a.getContentResolver().getType(u);
        return t == null ? "*/*" : t;
    }

    static void open(Activity a, DownloadItem d) {
        if (d.name.toLowerCase().endsWith(".apk")) {
            install(a, d);
        } else {
            view(a, d);
        }
    }

    private static void view(Activity a, DownloadItem d) {
        try {
            Uri u = shareable(a, d);
            a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u, type(a, d, u))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) {
            FileLog.e(e);
            toast(a, "No app can open this file, or it was moved");
        }
    }

    private static void install(Activity a, DownloadItem d) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            dialog(a).setTitle("Allow installing apps")
                    .setMessage("Android asks you to allow Conuse to install apps. Turn it on, come back and tap Install again. You can turn it off afterwards.")
                    .setPositiveButton("Open settings", (x, w) -> {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) {
                            FileLog.e(e);
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        dialog(a).setTitle("Install " + d.name + "?")
                .setMessage("Only install apps you trust. This one did not come from an app store.")
                .setPositiveButton("Install", (x, w) -> view(a, d))
                .setNegativeButton("Cancel", null)
                .show();
    }

    static void share(Activity a, DownloadItem d) {
        try {
            Uri u = shareable(a, d);
            Intent i = new Intent(Intent.ACTION_SEND).setType(type(a, d, u)).putExtra(Intent.EXTRA_STREAM, u)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(i, "Share"));
        } catch (Exception e) {
            FileLog.e(e);
            toast(a, "Couldn't share this file");
        }
    }

    private interface Done<T> {
        void done(T value);
    }

    private static <T> void load(Activity a, String message, Callable<T> work, Done<T> done) {
        AlertDialog wait = dialog(a).setMessage(message).setNegativeButton("Cancel", null).show();
        boolean[] cancelled = new boolean[1];
        wait.setOnCancelListener(x -> cancelled[0] = true);
        wait.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(x -> wait.cancel());
        Utilities.globalQueue.postRunnable(() -> {
            T value = null;
            Exception error = null;
            try {
                value = work.call();
            } catch (Exception e) {
                FileLog.e(e);
                error = e;
            }
            T v = value;
            Exception err = error;
            a.runOnUiThread(() -> {
                if (cancelled[0] || a.isFinishing() || a.isDestroyed()) return;
                wait.dismiss();
                if (err != null) {
                    dialog(a).setMessage(String.valueOf(err.getMessage())).setPositiveButton("OK", null).show();
                } else {
                    done.done(v);
                }
            });
        });
    }

    // ---- YouTube ----

    static void youtube(Activity a, String url) {
        if (!mayWrite(a)) return;
        if (!YouTube.isVideo(url)) {
            playlist(a, url);
            return;
        }
        load(a, "Asking YouTube…", () -> YouTube.load(url), video -> {
            List<String> labels = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            if (YouTube.isPlaylist(url)) {
                labels.add("Whole playlist or selected videos…");
                actions.add(() -> playlist(a, url));
            }
            for (YouTube.Quality q : video.qualities) {
                labels.add(q.label);
                actions.add(() -> {
                    Downloads.youtube(url, video.title, q.key);
                    toast(a, "Downloading. " + COPYRIGHT);
                });
            }
            if (video.thumbnail != null) {
                labels.add("Thumbnail (picture)");
                actions.add(() -> start(a, video.thumbnail, null,
                        "attachment; filename=\"" + FileNames.clean(video.title).replace('"', ' ') + ".jpg\"", "image/jpeg", null));
            }
            dialog(a).setTitle(video.title)
                    .setItems(labels.toArray(new CharSequence[0]), (d, w) -> actions.get(w).run())
                    .show();
        });
    }

    private static void playlist(Activity a, String url) {
        load(a, "Reading the playlist…", () -> YouTube.playlist(url), entries -> {
            if (entries.isEmpty()) {
                toast(a, "This playlist is empty");
                return;
            }
            CharSequence[] names = new CharSequence[entries.size()];
            boolean[] on = new boolean[entries.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = entries.get(i).title;
                on[i] = true;
            }
            AlertDialog list = dialog(a).setTitle(entries.size() + " videos")
                    .setMultiChoiceItems(names, on, (d, which, checked) -> on[which] = checked)
                    .setPositiveButton("Next", (d, w) -> playlistQuality(a, entries, on))
                    .setNeutralButton("None / all", null)
                    .setNegativeButton("Cancel", null)
                    .show();
            list.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                boolean any = false;
                for (boolean b : on) any |= b;
                for (int i = 0; i < on.length; i++) {
                    on[i] = !any;
                    list.getListView().setItemChecked(i, !any);
                }
            });
        });
    }

    private static void playlistQuality(Activity a, List<YouTube.Entry> entries, boolean[] on) {
        String[] labels = {"Best", "1080p", "720p", "480p", "360p", "144p", "Audio only (m4a)"};
        String[] keys = {"video:9999:mp4", "video:1080:mp4", "video:720:mp4", "video:480:mp4", "video:360:mp4", "video:144:mp4", "audio"};
        dialog(a).setTitle("Quality")
                .setItems(labels, (d, which) -> {
                    int n = 0;
                    for (int i = 0; i < on.length; i++) {
                        if (on[i]) {
                            Downloads.youtube(entries.get(i).url, entries.get(i).title, keys[which]);
                            n++;
                        }
                    }
                    toast(a, n + " videos added. " + COPYRIGHT);
                })
                .show();
    }

    // ---- pictures, videos and sound on any page ----

    /** {@code found} is the helper script's list of {url, kind, w, h}. */
    static void pageMedia(Activity a, JSONArray found, String userAgent, String pageUrl) {
        List<String> urls = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (int i = 0; found != null && i < found.length(); i++) {
            JSONObject o = found.optJSONObject(i);
            if (o == null) continue;
            String url = o.optString("url");
            String kind = o.optString("kind");
            int w = o.optInt("w"), h = o.optInt("h");
            String name = url.startsWith("data:") ? "embedded picture" : FileNames.guess(url, null);
            if (name.length() > 40) name = name.substring(0, 18) + "…" + name.substring(name.length() - 18);
            urls.add(url);
            labels.add(kind + (w > 0 && h > 0 ? " " + w + "×" + h : "") + " · " + name);
        }
        if (urls.isEmpty()) {
            toast(a, "No downloadable pictures or videos found. Start the video first, then try again.");
            return;
        }
        if (!mayWrite(a)) return;
        boolean[] on = new boolean[urls.size()];
        dialog(a).setTitle("Choose what to download")
                .setMultiChoiceItems(labels.toArray(new CharSequence[0]), on, (d, which, checked) -> on[which] = checked)
                .setPositiveButton("Download", (d, x) -> {
                    for (int i = 0; i < on.length; i++) {
                        if (on[i]) start(a, urls.get(i), userAgent, null, null, pageUrl);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

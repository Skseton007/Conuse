/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import com.conuse.ui.L;
import com.conuse.update.core.ApkDelta;
import com.conuse.update.core.Release;
import com.conuse.update.core.Sha256;
import com.conuse.update.core.Variant;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.util.List;

/**
 * Downloads one release APK (foreground service, so it keeps going when you leave the app), checks
 * its SHA-256 against the release, checks that it is Conuse signed with the same key and newer than
 * this build, then hands it to Android's package installer. Android always shows its own final
 * "Install" screen; nothing installs silently.
 */
public final class UpdateDownload {

    public enum State { IDLE, DOWNLOADING, VERIFYING, READY, FAILED }

    private static final String CHANNEL = "conuse_update";
    private static final int NOTIFICATION_ID = 70022;

    public static volatile State state = State.IDLE;
    public static volatile long done;
    public static volatile long total;
    public static volatile String error = "";
    public static volatile Release release;
    public static volatile Release.Asset asset;
    public static volatile File file;
    private static volatile boolean cancel;
    /** Install as soon as the file is ready (one-tap from the badge / "Update now"). */
    private static volatile boolean installWhenReady;

    private UpdateDownload() {
    }

    public static boolean busy() {
        return state == State.DOWNLOADING || state == State.VERIFYING;
    }

    /** Starts downloading the APK of this build type from a release. Returns false with a reason in {@link #error}. */
    public static boolean start(Context context, Release r, Variant variant, boolean installAfter) {
        if (busy()) {
            return true;
        }
        Release.Asset a = r.apk(variant);
        if (a == null) {
            error = L.t("This release has no " + variant.label + " APK.", "इस रिलीज़ में " + variant.label + " APK नहीं है।");
            state = State.FAILED;
            Updates.changed();
            return false;
        }
        if (!Sha256.valid(a.sha256)) {
            error = L.t("This release has no valid SHA-256 checksum, so Conuse will not install it.",
                    "इस रिलीज़ में सही SHA-256 चेकसम नहीं है, इसलिए Conuse इसे इंस्टॉल नहीं करेगा।");
            state = State.FAILED;
            Updates.changed();
            return false;
        }
        release = r;
        asset = a;
        file = new File(updatesDir(), safeName(a.name));
        installWhenReady = installAfter;
        cancel = false;
        done = 0;
        total = a.size;
        error = "";
        // already downloaded and checked earlier?
        if (file.exists() && file.length() == a.size && a.size > 0) {
            state = State.VERIFYING;
            Updates.changed();
            new Thread(() -> verifyAndFinish(context.getApplicationContext()), "ConuseUpdateVerify").start();
            return true;
        }
        state = State.DOWNLOADING;
        Updates.changed();
        Intent i = new Intent(context, Service_.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(i);
            } else {
                context.startService(i);
            }
        } catch (Exception e) {
            FileLog.e(e);
            // no service (background start not allowed): download anyway while Conuse is open
            new Thread(() -> run(context.getApplicationContext(), null), "ConuseUpdateDownload").start();
        }
        return true;
    }

    public static void cancel() {
        cancel = true;
    }

    public static int percent() {
        return total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
    }

    static File updatesDir() {
        File d = new File(ApplicationLoader.applicationContext.getCacheDir(), "conuse_update");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    private static String safeName(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    // ---- download ----

    static void run(Context c, Service service) {
        File part = new File(file.getPath() + ".part");
        // old files of other versions are removed (each APK is ~100-700 MB)
        File[] old = updatesDir().listFiles();
        if (old != null) {
            for (File f : old) {
                if (!f.getName().equals(file.getName()) && !f.getName().equals(part.getName())
                        && !f.getName().equals(file.getName() + ".delta")) {
                    f.delete();
                }
            }
        }
        long lastUi = 0;
        int attempts = 0;
        boolean whole = false;
        while (!cancel) {
            HttpURLConnection http = null;
            try {
                if (!whole && !part.exists()) {
                    if (fetchChanges(c, service)) {
                        state = State.VERIFYING;
                        Updates.changed();
                        if (Sha256.same(Sha256.ofFile(file), asset.sha256)) {
                            verifyAndFinish(c);
                            return;
                        }
                        file.delete();
                        state = State.DOWNLOADING;
                    }
                    if (cancel) {
                        break;
                    }
                    whole = true; // not possible with this pair of files: the usual full download
                    total = asset.size;
                    done = 0;
                }
                long have = part.exists() ? part.length() : 0;
                if (have > total && total > 0) {
                    part.delete();
                    have = 0;
                }
                URLConnection conn = new URL(asset.url).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", "Conuse-Android-Updater");
                conn.setRequestProperty("Accept", "application/octet-stream");
                if (have > 0) {
                    conn.setRequestProperty("Range", "bytes=" + have + "-");
                }
                if (conn instanceof HttpURLConnection) {
                    http = (HttpURLConnection) conn;
                    int code = http.getResponseCode();
                    if (code == 200) {
                        have = 0; // server ignored Range: start over
                    } else if (code != 206) {
                        throw new java.io.IOException("HTTP " + code);
                    }
                } else {
                    have = 0; // not HTTP (test file): no ranges
                }
                try (InputStream in = conn.getInputStream(); RandomAccessFile out = new RandomAccessFile(part, "rw")) {
                    out.setLength(have);
                    out.seek(have);
                    byte[] buf = new byte[128 * 1024];
                    int n;
                    done = have;
                    while (!cancel && (n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        long now = SystemClock.elapsedRealtime();
                        if (now - lastUi > 500) {
                            lastUi = now;
                            Updates.changed();
                            if (service != null) {
                                notifyProgress(service);
                            }
                        }
                    }
                }
                if (cancel) {
                    break;
                }
                if (total > 0 && part.length() < total) {
                    throw new java.io.IOException("connection ended early");
                }
                if (!part.renameTo(file)) {
                    throw new java.io.IOException("could not save the file");
                }
                state = State.VERIFYING;
                Updates.changed();
                verifyAndFinish(c);
                return;
            } catch (Exception e) {
                FileLog.e(e);
                attempts++;
                if (attempts >= 6 || cancel) {
                    fail(c, Updates.online()
                            ? L.t("Download stopped (" + e.getMessage() + "). Tap “Update now” to continue where it stopped.",
                                  "डाउनलोड रुक गया (" + e.getMessage() + ")। जहाँ रुका वहीं से आगे के लिए “अभी अपडेट करें” दबाएँ।")
                            : L.t("No internet. Tap “Update now” again to continue where it stopped.",
                                  "इंटरनेट नहीं है। जहाँ रुका वहीं से आगे के लिए “अभी अपडेट करें” फिर दबाएँ।"));
                    return;
                }
                SystemClock.sleep(Math.min(30000, 2000L * attempts * attempts));
            } finally {
                if (http != null) {
                    try {
                        InputStream err = http.getErrorStream();
                        if (err != null) {
                            err.close();
                        }
                    } catch (Exception ignore) {
                    }
                }
            }
        }
        state = State.IDLE; // cancelled; the .part file stays for a later resume
        done = 0;
        Updates.changed();
        cancelNotification(c);
    }

    /**
     * Builds the new APK from the installed one + the changed parts (about 40 instead of 270 MB). True = the file is
     * there (not checked yet), false = do a full download. A broken connection throws; the next try goes on from there.
     */
    private static boolean fetchChanges(Context c, Service service) throws java.io.IOException {
        long size = asset.size;
        if (size <= 0 || !asset.url.startsWith("http")) {
            return false;
        }
        List<ApkDelta.Piece> plan;
        File delta = new File(file.getPath() + ".delta");
        try (RandomAccessFile mine = new RandomAccessFile(c.getApplicationInfo().sourceDir, "r")) {
            int tail = (int) Math.min(size, ApkDelta.TAIL);
            byte[] end = range(size - tail, tail);
            long[] dir = end == null ? null : ApkDelta.directory(end, size);
            if (dir == null || dir[1] > 8 << 20) {
                return false;
            }
            byte[] fresh = range(dir[0], (int) dir[1]);
            long mySize = mine.length();
            byte[] myEnd = local(mine, mySize - Math.min(mySize, ApkDelta.TAIL), (int) Math.min(mySize, ApkDelta.TAIL));
            long[] myDir = ApkDelta.directory(myEnd, mySize);
            if (fresh == null || myDir == null || myDir[1] > 8 << 20) {
                return false;
            }
            plan = ApkDelta.plan(ApkDelta.entries(fresh), ApkDelta.entries(local(mine, myDir[0], (int) myDir[1])), size, e -> {
                try {
                    return ApkDelta.dataStart(e, local(mine, e.header, 30));
                } catch (java.io.IOException x) {
                    return -1;
                }
            });
            long fetch = ApkDelta.toFetch(plan);
            if (fetch > size * 8 / 10) {
                return false; // hardly anything in common
            }
            total = fetch;
            done = 0;
            byte[] buf = new byte[128 * 1024];
            long lastUi = 0;
            try (RandomAccessFile out = new RandomAccessFile(delta, "rw")) {
                long have = Math.min(out.length(), size);
                out.setLength(have);
                out.seek(have);
                for (ApkDelta.Piece p : plan) {
                    long skip = Math.min(p.length, Math.max(0, have - p.at)); // written before the connection broke
                    long left = p.length - skip;
                    if (p.local < 0) {
                        done += skip;
                    }
                    if (left == 0) {
                        continue;
                    }
                    HttpURLConnection http = null;
                    try {
                        InputStream in = null;
                        if (p.local >= 0) {
                            mine.seek(p.local + skip);
                        } else {
                            http = open(p.at + skip, left);
                            if (http.getResponseCode() != 206) {
                                return false;
                            }
                            in = http.getInputStream();
                        }
                        while (left > 0) {
                            if (cancel) {
                                return false;
                            }
                            int want = (int) Math.min(buf.length, left);
                            int n = in == null ? mine.read(buf, 0, want) : in.read(buf, 0, want);
                            if (n <= 0) {
                                throw new java.io.IOException("connection ended early");
                            }
                            out.write(buf, 0, n);
                            left -= n;
                            if (in != null) {
                                done += n;
                            }
                            long now = SystemClock.elapsedRealtime();
                            if (now - lastUi > 500) {
                                lastUi = now;
                                Updates.changed();
                                if (service != null) {
                                    notifyProgress(service);
                                }
                            }
                        }
                    } finally {
                        if (http != null) {
                            http.disconnect();
                        }
                    }
                }
            }
        }
        android.util.Log.i("ConuseUpdate", "fetched " + (done >> 20) + " MB of " + (size >> 20) + " MB, the rest came from the installed app");
        return delta.renameTo(file);
    }

    private static byte[] local(RandomAccessFile f, long at, int length) throws java.io.IOException {
        byte[] b = new byte[length];
        f.seek(at);
        f.readFully(b);
        return b;
    }

    private static HttpURLConnection open(long at, long length) throws java.io.IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(asset.url).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(30000);
        h.setRequestProperty("User-Agent", "Conuse-Android-Updater");
        h.setRequestProperty("Accept", "application/octet-stream");
        h.setRequestProperty("Accept-Encoding", "identity");
        h.setRequestProperty("Range", "bytes=" + at + "-" + (at + length - 1));
        return h;
    }

    /** A few bytes of the new APK; null = the server does not serve parts. */
    private static byte[] range(long at, int length) throws java.io.IOException {
        HttpURLConnection h = open(at, length);
        try {
            if (h.getResponseCode() != 206) {
                return null;
            }
            byte[] b = new byte[length];
            try (java.io.DataInputStream in = new java.io.DataInputStream(h.getInputStream())) {
                in.readFully(b);
            }
            return b;
        } finally {
            h.disconnect();
        }
    }

    private static void verifyAndFinish(Context c) {
        try {
            String sha = Sha256.ofFile(file);
            if (!Sha256.same(sha, asset.sha256)) {
                file.delete();
                fail(c, L.t("The downloaded file did not match the release checksum (SHA-256), so it was deleted. Nothing was installed. Please try again.",
                        "डाउनलोड की गई फ़ाइल रिलीज़ के चेकसम (SHA-256) से मेल नहीं खाई, इसलिए हटा दी गई। कुछ इंस्टॉल नहीं हुआ। फिर कोशिश करें।"));
                return;
            }
            String problem = checkApk(c, file);
            if (problem != null) {
                file.delete();
                fail(c, problem);
                return;
            }
            state = State.READY;
            Updates.changed();
            if (installWhenReady) {
                AndroidUtilities.runOnUIThread(() -> {
                    Activity a = foreground();
                    if (a != null) {
                        install(a);
                    } else {
                        notifyReady(c);
                    }
                });
            } else {
                notifyReady(c);
            }
        } catch (Exception e) {
            FileLog.e(e);
            fail(c, L.t("Could not check the downloaded file.", "डाउनलोड की गई फ़ाइल जाँची नहीं जा सकी।"));
        }
    }

    /** Same app, same signing key, newer than this build. null = fine. */
    static String checkApk(Context c, File apk) {
        PackageManager pm = c.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo info = pm.getPackageArchiveInfo(apk.getPath(), flags);
        if (info == null) {
            return L.t("The downloaded file is not a valid app.", "डाउनलोड की गई फ़ाइल सही ऐप नहीं है।");
        }
        if (!c.getPackageName().equals(info.packageName)) {
            return L.t("The downloaded file is a different app, so it was not installed.", "डाउनलोड की गई फ़ाइल कोई दूसरा ऐप है, इसलिए इंस्टॉल नहीं की गई।");
        }
        long newCode = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        if (newCode <= Updates.installedCode()) {
            return L.t("The downloaded build is not newer than the one you have, so Android would refuse it.",
                    "डाउनलोड किया गया बिल्ड आपके वाले से नया नहीं है, इसलिए Android इसे मना कर देगा।");
        }
        try {
            if (!sameSigner(pm, c.getPackageName(), info)) {
                return L.t("The downloaded file is signed with a different key, so it cannot replace your Conuse (your logins stay safe). Nothing was installed.",
                        "डाउनलोड की गई फ़ाइल किसी दूसरी की (key) से साइन है, इसलिए आपके Conuse की जगह नहीं ले सकती (आपके लॉगिन सुरक्षित हैं)। कुछ इंस्टॉल नहीं हुआ।");
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private static boolean sameSigner(PackageManager pm, String pkg, PackageInfo archive) throws Exception {
        android.content.pm.Signature[] mine;
        android.content.pm.Signature[] theirs;
        if (Build.VERSION.SDK_INT >= 28) {
            PackageInfo self = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
            mine = self.signingInfo != null ? self.signingInfo.getApkContentsSigners() : null;
            theirs = archive.signingInfo != null ? archive.signingInfo.getApkContentsSigners() : null;
        } else {
            mine = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures;
            theirs = archive.signatures;
        }
        if (mine == null || theirs == null || mine.length == 0 || theirs.length == 0) {
            return true; // cannot tell here; Android's installer still refuses a different key
        }
        for (android.content.pm.Signature s : theirs) {
            boolean found = false;
            for (android.content.pm.Signature m : mine) {
                if (m.equals(s)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static void fail(Context c, String why) {
        error = why;
        state = State.FAILED;
        Updates.changed();
        cancelNotification(c);
    }

    // ---- install ----

    /** True when Android allows Conuse to open the installer ("Install unknown apps" allowed). */
    public static boolean canInstall(Context c) {
        return Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls();
    }

    /** Android's "Install unknown apps" page for Conuse. */
    public static void openInstallPermission(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            FileLog.e(e);
            try {
                a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            } catch (Exception ignore) {
            }
        }
    }

    /** Hands the verified APK to Android's installer (or opens the Update page to ask for the permission first). */
    public static void install(Activity a) {
        if (state != State.READY || file == null || !file.exists()) {
            return;
        }
        if (!canInstall(a)) {
            UpdateActivity.openFrom(a, false); // the page explains "Install unknown apps" with a button
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(a, a.getPackageName() + ".provider", file);
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            cancelNotification(a);
        } catch (Exception e) {
            FileLog.e(e);
            error = L.t("Android's installer could not be opened.", "Android का इंस्टॉलर नहीं खुल सका।");
            state = State.FAILED;
            Updates.changed();
        }
    }

    private static Activity foreground() {
        try {
            org.telegram.ui.LaunchActivity la = org.telegram.ui.LaunchActivity.instance;
            if (la != null && !la.isFinishing() && !ApplicationLoader.mainInterfacePaused) {
                return la;
            }
        } catch (Throwable ignore) {
        }
        return null;
    }

    // ---- notification ----

    private static NotificationManager nm(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Conuse updates", NotificationManager.IMPORTANCE_LOW));
        }
        return nm;
    }

    private static Notification.Builder builder(Context c) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        Intent open = new Intent(c, org.telegram.ui.LaunchActivity.class).setAction(UpdateActivity.ACTION_OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        b.setSmallIcon(R.drawable.notification)
                .setContentIntent(PendingIntent.getActivity(c, 7, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setOnlyAlertOnce(true);
        return b;
    }

    static Notification progressNotification(Context c) {
        Release r = release;
        return builder(c)
                .setContentTitle(L.t("Downloading Conuse ", "Conuse डाउनलोड हो रहा है ") + (r != null ? r.label() : ""))
                .setContentText(percent() + "% · " + AndroidUtilities.formatFileSize(done) + " / " + AndroidUtilities.formatFileSize(total))
                .setProgress(100, percent(), total <= 0)
                .setOngoing(true)
                .build();
    }

    static void notifyProgress(Service s) {
        try {
            nm(s).notify(NOTIFICATION_ID, progressNotification(s));
        } catch (Exception ignore) {
        }
    }

    private static void notifyReady(Context c) {
        try {
            nm(c).notify(NOTIFICATION_ID, builder(c)
                    .setContentTitle(L.t("Conuse update ready", "Conuse अपडेट तैयार है"))
                    .setContentText(L.t("Tap to install ", "इंस्टॉल करने के लिए टैप करें ") + (release != null ? release.label() : ""))
                    .setAutoCancel(true)
                    .build());
        } catch (Exception ignore) {
        }
    }

    private static void cancelNotification(Context c) {
        try {
            nm(c).cancel(NOTIFICATION_ID);
        } catch (Exception ignore) {
        }
    }

    /** The foreground service that keeps the download alive while Conuse is in the background. */
    public static class Service_ extends Service {
        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            try {
                Notification n = progressNotification(this);
                nm(this);
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
                } else {
                    startForeground(NOTIFICATION_ID, n);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            if (file == null || asset == null) {
                stopSelf();
                return START_NOT_STICKY;
            }
            new Thread(() -> {
                try {
                    run(getApplicationContext(), this);
                } finally {
                    AndroidUtilities.runOnUIThread(() -> {
                        boolean keep = state == State.READY; // "ready, tap to install" stays; progress goes
                        if (Build.VERSION.SDK_INT >= 24) {
                            stopForeground(keep ? STOP_FOREGROUND_DETACH : STOP_FOREGROUND_REMOVE);
                        } else {
                            stopForeground(!keep);
                        }
                        stopSelf();
                    });
                }
            }, "ConuseUpdateDownload").start();
            return START_NOT_STICKY;
        }
    }
}

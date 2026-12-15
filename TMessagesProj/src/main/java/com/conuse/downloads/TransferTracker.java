/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.downloads;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.FileLoadOperation;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.FileUploadOperation;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Live list of downloads and uploads for the download manager screen.
 *
 * Fed by one-line hooks in ImageLoader's FileLoader delegate (every transfer of every account passes
 * there). Small files (thumbnails, stickers, avatars) are skipped so the list shows real files.
 * Kept in memory for this app session; finished downloads from earlier sessions come from
 * DownloadController's "recent downloads" list when the screen opens.
 */
public final class TransferTracker {

    /** Transfers smaller than this are not listed. */
    public static final long MIN_TRACKED_BYTES = 256 * 1024;
    private static final int MAX_FINISHED_KEPT = 100;
    private static final long SPEED_SAMPLE_MS = 700;

    public enum State { RUNNING, PAUSED, DONE, FAILED, CANCELLED }

    public static final class Item {
        public final String key;
        public final int account;
        public final boolean upload;
        public final String location;
        public String title;
        public volatile long loaded;
        public volatile long total;
        public volatile State state = State.RUNNING;
        /** Bytes per second, smoothed. */
        public volatile double speed;
        public long startedAt;
        public long finishedAt;
        /** For downloads: the MessageObject, when known. For uploads: the message being sent. */
        public Object parent;
        public TLRPC.Document document;
        public boolean uploadEncrypted;
        public int uploadType;
        public boolean uploadResumable;
        private long sampleTime;
        private long sampleBytes;
        private boolean pausing;
        private boolean cancelling;
        private volatile boolean lookupPosted;

        Item(String key, int account, boolean upload, String location) {
            this.key = key;
            this.account = account;
            this.upload = upload;
            this.location = location;
            this.startedAt = System.currentTimeMillis();
        }

        public int progressPercent() {
            return total > 0 ? (int) Math.min(100, loaded * 100 / total) : 0;
        }

        /** Last progress event (elapsedRealtime). */
        public volatile long lastUpdate;

        /** Current speed; 0 when no progress arrived for a few seconds (stalled or stopped by the app). */
        public double currentSpeed() {
            return SystemClock.elapsedRealtime() - lastUpdate > 5000 ? 0 : speed;
        }

        /** Seconds left at the current speed, or -1 if unknown. */
        public long etaSeconds() {
            double s = currentSpeed();
            if (state != State.RUNNING || s < 1 || total <= 0 || loaded >= total) {
                return -1;
            }
            return (long) Math.ceil((total - loaded) / s);
        }

        public boolean canPause() {
            return state == State.RUNNING && (upload ? uploadResumable && parent instanceof MessageObject : document != null);
        }

        public boolean canResume() {
            return (state == State.PAUSED || state == State.FAILED) && (upload ? parent instanceof MessageObject : document != null);
        }

        public boolean canCancel() {
            return state == State.RUNNING || state == State.PAUSED;
        }
    }

    public interface Listener {
        void onTransfersChanged();
    }

    private static volatile TransferTracker instance;

    public static TransferTracker getInstance() {
        TransferTracker local = instance;
        if (local == null) {
            synchronized (TransferTracker.class) {
                local = instance;
                if (local == null) {
                    instance = local = new TransferTracker();
                }
            }
        }
        return local;
    }

    private final LinkedHashMap<String, Item> items = new LinkedHashMap<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private boolean notifyScheduled;

    private TransferTracker() {
    }

    private static String key(int account, boolean upload, String location) {
        return account + (upload ? ":u:" : ":d:") + location;
    }

    // ---- hooks (called from FileLoader threads) ----

    public void onDownloadProgress(int account, FileLoadOperation operation, String location, long loaded, long total) {
        if (location == null || total < MIN_TRACKED_BYTES || operation != null && operation.conuseIsPreload()) {
            return;
        }
        Item item;
        synchronized (items) {
            String k = key(account, false, location);
            item = items.get(k);
            if (item == null) {
                item = new Item(k, account, false, location);
                Object parent = operation != null ? operation.parentObject : null;
                item.parent = parent;
                if (parent instanceof MessageObject) {
                    MessageObject messageObject = (MessageObject) parent;
                    item.document = messageObject.getDocument();
                    item.title = documentTitle(messageObject);
                }
                if (item.title == null) {
                    item.title = location;
                }
                items.put(k, item);
            }
            if (item.state != State.RUNNING && !item.pausing && !item.cancelling) {
                item.state = State.RUNNING;
            }
            sample(item, loaded, total);
        }
        scheduleNotify();
    }

    public void onDownloadDone(int account, String location, File file) {
        finish(key(account, false, location), State.DONE);
    }

    public void onDownloadFailed(int account, String location, int canceled) {
        // Telegram's "cancel" keeps the partial file (it is the chat's pause button): shown as paused, can resume
        finish(key(account, false, location), canceled != 0 ? State.PAUSED : State.FAILED);
    }

    /** FileLoader.cancelLoadFile (chat's pause, closing a video, …): sent at once, the operation may never report it. */
    public void onDownloadStopped(int account, String location) {
        if (location != null) {
            finish(key(account, false, location), State.PAUSED);
        }
    }

    public void onUploadProgress(int account, FileUploadOperation operation, String location, long uploaded, long total, boolean encrypted) {
        if (location == null || total < MIN_TRACKED_BYTES) {
            return;
        }
        synchronized (items) {
            String k = key(account, true, location);
            Item item = items.get(k);
            if (item == null) {
                item = new Item(k, account, true, location);
                item.title = new File(location).getName();
                item.uploadEncrypted = encrypted;
                items.put(k, item);
            }
            if (operation != null) {
                item.uploadType = operation.conuseGetType();
                item.uploadResumable = operation.conuseCanResume();
            }
            if (item.parent == null && !item.lookupPosted) {
                // SendMessagesHelper's delayed-message map belongs to the UI thread.
                item.lookupPosted = true;
                final Item target = item;
                AndroidUtilities.runOnUIThread(() -> {
                    target.parent = SendMessagesHelper.getInstance(account).conuseFindUploadingMessage(location);
                    target.lookupPosted = false;
                });
            }
            if (item.state != State.RUNNING && !item.pausing && !item.cancelling) {
                item.state = State.RUNNING;
            }
            sample(item, uploaded, total);
        }
        scheduleNotify();
    }

    public void onUploadDone(int account, String location) {
        finish(key(account, true, location), State.DONE);
    }

    public void onUploadFailed(int account, String location) {
        finish(key(account, true, location), State.FAILED);
    }

    private void sample(Item item, long loaded, long total) {
        long now = SystemClock.elapsedRealtime();
        item.lastUpdate = now;
        item.total = total;
        if (item.sampleTime == 0) {
            item.sampleTime = now;
            item.sampleBytes = loaded;
        } else if (now - item.sampleTime >= SPEED_SAMPLE_MS) {
            double instant = (loaded - item.sampleBytes) * 1000.0 / (now - item.sampleTime);
            if (instant >= 0) {
                item.speed = item.speed <= 0 ? instant : item.speed * 0.6 + instant * 0.4;
            }
            item.sampleTime = now;
            item.sampleBytes = loaded;
        }
        item.loaded = loaded;
    }

    private void finish(String k, State state) {
        synchronized (items) {
            Item item = items.get(k);
            if (item == null) {
                return;
            }
            if ((item.state == State.DONE || item.state == State.CANCELLED || item.state == State.PAUSED) && !item.pausing && !item.cancelling
                    && (state == State.PAUSED || state == State.CANCELLED)) {
                return; // a late second "stopped" event for a transfer that already ended or was paused
            }
            if (item.pausing) {
                item.pausing = false;
                item.state = State.PAUSED;
            } else if (item.cancelling) {
                item.cancelling = false;
                item.state = State.CANCELLED;
            } else {
                item.state = state;
            }
            if (item.state == State.DONE) {
                item.loaded = item.total;
            }
            item.speed = 0;
            item.sampleTime = 0;
            item.finishedAt = System.currentTimeMillis();
            if (item.state == State.DONE && item.total >= 1024 * 1024) {
                // Conuse: one line per finished transfer (no names): size, time, average speed, setting
                long ms = Math.max(1, item.finishedAt - item.startedAt);
                android.util.Log.i("ConuseTransfer", String.format(java.util.Locale.US, "%s done: %.1f MB in %.1f s = %.2f MB/s (parallel=%d, premium=%b)",
                        item.upload ? "upload" : "download", item.total / 1048576.0, ms / 1000.0, item.total / 1048576.0 / (ms / 1000.0),
                        com.conuse.transfer.TransferSettings.getParallelConnections(),
                        org.telegram.messenger.UserConfig.getInstance(item.account).isPremium()));
            }
            trimFinished();
        }
        scheduleNotify();
    }

    private void trimFinished() {
        int finished = 0;
        for (Item item : items.values()) {
            if (item.state == State.DONE || item.state == State.CANCELLED) {
                finished++;
            }
        }
        Iterator<Item> it = items.values().iterator();
        while (finished > MAX_FINISHED_KEPT && it.hasNext()) {
            Item item = it.next();
            if (item.state == State.DONE || item.state == State.CANCELLED) {
                it.remove();
                finished--;
            }
        }
    }

    // ---- actions (UI thread) ----

    public void pause(Item item) {
        if (!item.canPause()) {
            return;
        }
        synchronized (items) {
            item.pausing = true;
            item.state = State.PAUSED;
            item.speed = 0;
        }
        if (item.upload) {
            // Stops the upload but keeps its saved progress; the message shows as not sent until resumed.
            FileLoader.getInstance(item.account).conusePauseFileUpload(item.location, item.uploadEncrypted);
        } else {
            // Keeps the partial file and its parts list; loading the same document again continues from there.
            FileLoader.getInstance(item.account).cancelLoadFile(item.document);
        }
        scheduleNotify();
    }

    public void resume(Item item) {
        if (!item.canResume()) {
            return;
        }
        synchronized (items) {
            item.pausing = false;
            item.cancelling = false;
            item.state = State.RUNNING;
            item.sampleTime = 0;
        }
        try {
            if (item.upload) {
                // Telegram's own "resend": the upload restarts and continues from the last saved part.
                SendMessagesHelper.getInstance(item.account).retrySendMessage((MessageObject) item.parent, false, 0);
            } else {
                FileLoader.getInstance(item.account).loadFile(item.document, item.parent, FileLoader.PRIORITY_NORMAL, 0);
            }
        } catch (Exception e) {
            FileLog.e(e);
            synchronized (items) {
                item.state = State.FAILED;
            }
        }
        scheduleNotify();
    }

    public void cancel(Item item) {
        if (!item.canCancel()) {
            return;
        }
        boolean wasPaused = item.state == State.PAUSED;
        synchronized (items) {
            item.cancelling = !wasPaused;
            item.pausing = false;
            item.state = State.CANCELLED;
            item.speed = 0;
        }
        if (item.upload) {
            if (item.parent instanceof MessageObject) {
                // Same as cancelling a sending message in the chat: stops the upload and removes the message.
                SendMessagesHelper.getInstance(item.account).cancelSendingMessage((MessageObject) item.parent);
            } else {
                FileLoader.getInstance(item.account).cancelFileUpload(item.location, item.uploadEncrypted);
            }
        } else {
            // Deletes the partial file.
            FileLoader.getInstance(item.account).cancelLoadFile(item.location);
        }
        scheduleNotify();
    }

    public void clearFinished() {
        synchronized (items) {
            Iterator<Item> it = items.values().iterator();
            while (it.hasNext()) {
                State s = it.next().state;
                if (s == State.DONE || s == State.CANCELLED || s == State.FAILED) {
                    it.remove();
                }
            }
        }
        scheduleNotify();
    }

    // ---- reading ----

    /** Running and paused first (newest first), then finished (newest first). */
    public List<Item> snapshot() {
        ArrayList<Item> active = new ArrayList<>();
        ArrayList<Item> finished = new ArrayList<>();
        synchronized (items) {
            for (Item item : items.values()) {
                (item.state == State.RUNNING || item.state == State.PAUSED ? active : finished).add(0, item);
            }
        }
        active.addAll(finished);
        return active;
    }

    /** Adds finished downloads from earlier sessions (DownloadController's recent list) once. */
    public void importRecentDownloads() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.getInstance(a).isClientActivated()) {
                continue;
            }
            ArrayList<MessageObject> recent = new ArrayList<>(DownloadController.getInstance(a).recentDownloadingFiles);
            synchronized (items) {
                for (int i = recent.size() - 1; i >= 0; i--) {
                    MessageObject messageObject = recent.get(i);
                    TLRPC.Document document = messageObject.getDocument();
                    if (document == null) {
                        continue;
                    }
                    String location = FileLoader.getAttachFileName(document);
                    String k = key(a, false, location);
                    if (items.containsKey(k)) {
                        continue;
                    }
                    Item item = new Item(k, a, false, location);
                    item.parent = messageObject;
                    item.document = document;
                    item.title = documentTitle(messageObject);
                    item.total = item.loaded = document.size;
                    item.state = State.DONE;
                    item.startedAt = item.finishedAt = messageObject.messageOwner != null ? messageObject.messageOwner.date * 1000L : 0;
                    items.put(k, item);
                }
            }
        }
    }

    private static String documentTitle(MessageObject messageObject) {
        String name = messageObject.getDocumentName();
        if (name == null || name.isEmpty()) {
            name = messageObject.getFileName();
        }
        return name;
    }

    // ---- listeners ----

    public void addListener(Listener listener) {
        AndroidUtilities.runOnUIThread(() -> {
            if (!listeners.contains(listener)) {
                listeners.add(listener);
            }
        });
    }

    public void removeListener(Listener listener) {
        AndroidUtilities.runOnUIThread(() -> listeners.remove(listener));
    }

    private void scheduleNotify() {
        synchronized (this) {
            if (notifyScheduled) {
                return;
            }
            notifyScheduled = true;
        }
        AndroidUtilities.runOnUIThread(() -> {
            synchronized (TransferTracker.this) {
                notifyScheduled = false;
            }
            for (Listener listener : new ArrayList<>(listeners)) {
                listener.onTransfersChanged();
            }
        }, 300);
    }
}

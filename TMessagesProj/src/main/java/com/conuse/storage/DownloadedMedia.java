/*
 * Conuse - unofficial Telegram client. GPL v2 or later.
 */
package com.conuse.storage;

import com.conuse.accounts.AccountSlots;

import org.telegram.messenger.FileLoader;
import org.telegram.messenger.UserConfig;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Photos, videos, files and voice messages Telegram downloaded, per ID. All IDs share the same
 * folders; which ID a file came from is written in each ID's file list ({@code FilePathDatabase}).
 * Background thread only.
 */
final class DownloadedMedia {

    private static final int[] FOLDERS = {FileLoader.MEDIA_DIR_IMAGE, FileLoader.MEDIA_DIR_IMAGE_PUBLIC, FileLoader.MEDIA_DIR_VIDEO,
            FileLoader.MEDIA_DIR_VIDEO_PUBLIC, FileLoader.MEDIA_DIR_DOCUMENT, FileLoader.MEDIA_DIR_FILES,
            FileLoader.MEDIA_DIR_AUDIO, FileLoader.MEDIA_DIR_STORIES};

    /** Files of nobody in particular (older downloads, IDs that are gone). */
    static final int UNKNOWN = -1;

    /** Bytes per account slot; {@link #UNKNOWN} for the rest. */
    final Map<Integer, Long> bytes = new HashMap<>();
    private final Map<Integer, List<File>> files = new HashMap<>();
    long total;

    static DownloadedMedia read() {
        DownloadedMedia m = new DownloadedMedia();
        Map<Integer, Set<String>> owned = new HashMap<>();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (AccountSlots.isLive(a) && UserConfig.getInstance(a).isClientActivated()) {
                owned.put(a, FileLoader.getInstance(a).getFileDatabase().conusePaths());
            }
        }
        File cache = FileLoader.checkDirectory(FileLoader.MEDIA_DIR_CACHE);
        Set<String> seen = new HashSet<>();
        for (int type : FOLDERS) {
            File dir = FileLoader.checkDirectory(type);
            if (dir != null && !dir.equals(cache)) {
                m.walk(dir, owned, seen);
            }
        }
        return m;
    }

    private void walk(File dir, Map<Integer, Set<String>> owned, Set<String> seen) {
        File[] list = dir.listFiles();
        if (list == null) {
            return;
        }
        for (File f : list) {
            if (f.isDirectory()) {
                walk(f, owned, seen);
            } else if (!".nomedia".equals(f.getName()) && seen.add(f.getPath())) {
                boolean any = false;
                for (Map.Entry<Integer, Set<String>> e : owned.entrySet()) {
                    if (e.getValue().contains(f.getPath())) {
                        add(e.getKey(), f);
                        any = true;
                    }
                }
                if (!any) {
                    add(UNKNOWN, f);
                }
                total += f.length();
            }
        }
    }

    private void add(int slot, File f) {
        Long b = bytes.get(slot);
        bytes.put(slot, (b == null ? 0 : b) + f.length());
        List<File> l = files.get(slot);
        if (l == null) {
            files.put(slot, l = new ArrayList<>());
        }
        l.add(f);
    }

    /** Deletes one ID's files; a file another ID also has stays. {@code slot} null = everything. Returns the bytes freed. */
    long delete(Integer slot) {
        Set<String> others = new HashSet<>();
        List<File> todo = new ArrayList<>();
        for (Map.Entry<Integer, List<File>> e : files.entrySet()) {
            if (slot == null || e.getKey().equals(slot)) {
                todo.addAll(e.getValue());
            } else {
                for (File f : e.getValue()) {
                    others.add(f.getPath());
                }
            }
        }
        long freed = 0;
        List<String> gone = new ArrayList<>();
        for (File f : todo) {
            if (others.contains(f.getPath())) {
                continue;
            }
            long len = f.length();
            if (f.delete()) {
                freed += len;
                gone.add(f.getPath());
            }
        }
        DailyCacheClean.forget(gone);
        return freed;
    }
}

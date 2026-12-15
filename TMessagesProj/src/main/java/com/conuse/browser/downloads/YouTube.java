/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import android.os.Build;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.playlist.PlaylistInfo;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.Stream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * YouTube stream addresses through NewPipe Extractor (GPL-3.0). YouTube changes often; when this breaks,
 * raise the NewPipeExtractor version in TMessagesProj/build.gradle and rebuild. All calls block.
 */
public final class YouTube {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";
    private static boolean ready;

    public static final class Quality {
        /** e.g. "video:1080:mp4" */
        public String key;
        public String label;
    }

    public static final class Video {
        public String title;
        public String thumbnail;
        public final List<Quality> qualities = new ArrayList<>();
    }

    public static final class Entry {
        public String title;
        public String url;
    }

    static final class Streams {
        String videoUrl;
        String audioUrl;
        boolean webm;
    }

    private YouTube() {
    }

    /** True for a single video page. */
    public static boolean isVideo(String url) {
        return url != null && url.matches("https?://(www\\.|m\\.|music\\.)?(youtube\\.com/(watch\\?|shorts/|live/)|youtu\\.be/).*");
    }

    public static boolean isPlaylist(String url) {
        return url != null && url.matches("https?://(www\\.|m\\.|music\\.)?youtube\\.com/.*[?&]list=[^&]+.*");
    }

    private static synchronized void init() {
        if (!ready) {
            NewPipe.init(new Net(), new Localization("en", "US"));
            ready = true;
        }
    }

    private static StreamInfo info(String url) throws IOException {
        init();
        try {
            return StreamInfo.getInfo(ServiceList.YouTube, url);
        } catch (Exception e) {
            throw new IOException("YouTube didn't give the video: " + e.getMessage(), e);
        }
    }

    private static boolean direct(Stream s) {
        return s.isUrl() && s.getDeliveryMethod() == DeliveryMethod.PROGRESSIVE_HTTP;
    }

    private static int height(VideoStream v) {
        String r = v.getResolution();
        int p = r.indexOf('p');
        try {
            return Integer.parseInt(p > 0 ? r.substring(0, p) : r);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String container(VideoStream v) {
        String s = v.getFormat() == null ? "" : v.getFormat().getSuffix();
        return s.equals("mp4") || s.equals("webm") ? s : "";
    }

    /** Best picture-only stream per height, tallest first: H.264 MP4 where it exists (joins on every phone), else WebM. */
    private static Map<Integer, VideoStream> byHeight(StreamInfo info) {
        Map<Integer, VideoStream> out = new TreeMap<>(Collections.reverseOrder());
        for (VideoStream v : info.getVideoOnlyStreams()) {
            if (!direct(v) || container(v).isEmpty()) continue;
            // Android can only join Opus sound (WebM) from version 10
            if (container(v).equals("webm") && Build.VERSION.SDK_INT < 29) continue;
            String codec = v.getCodec() == null ? "" : v.getCodec();
            if (codec.startsWith("av01")) continue;
            VideoStream old = out.get(height(v));
            if (old == null || (container(v).equals("mp4") && !container(old).equals("mp4"))) {
                out.put(height(v), v);
            }
        }
        return out;
    }

    private static AudioStream audio(StreamInfo info, boolean webm) {
        AudioStream best = null;
        for (AudioStream a : info.getAudioStreams()) {
            if (!direct(a) || a.getFormat() == null) continue;
            String s = a.getFormat().getSuffix();
            boolean fits = webm ? (s.equals("webm") || s.equals("opus")) : s.equals("m4a");
            // keep the original language when YouTube offers dubbed tracks
            if (!fits || (a.getAudioTrackType() != null && !"ORIGINAL".equals(a.getAudioTrackType().name()))) continue;
            if (best == null || a.getAverageBitrate() > best.getAverageBitrate()) {
                best = a;
            }
        }
        return best;
    }

    /**
     * Update Phase 9.3: the sound-only stream for "Audio only" playback, about 128 kbps (itag 140 m4a
     * or 251 opus), never below ~48 kbps. Returns {url, itag, kbps}.
     */
    public static String[] audioOnlyStream(String url) throws IOException {
        StreamInfo info = info(url);
        AudioStream best = null;
        int bestScore = Integer.MAX_VALUE;
        for (AudioStream a : info.getAudioStreams()) {
            if (!direct(a) || a.getFormat() == null) continue;
            if (a.getAudioTrackType() != null && !"ORIGINAL".equals(a.getAudioTrackType().name())) continue;
            String suffix = a.getFormat().getSuffix();
            if ((suffix.equals("webm") || suffix.equals("opus")) && Build.VERSION.SDK_INT < 21) continue;
            int kbps = Math.max(0, a.getAverageBitrate()) / 1000;
            if (kbps == 0) kbps = a.getBitrate() / 1000;
            // closest to 128 kbps, m4a first on a tie; streams under 48 kbps only if nothing else
            int score = Math.abs(kbps - 128) + (kbps < 48 ? 1000 : 0) + (suffix.equals("m4a") ? 0 : 1);
            if (score < bestScore) {
                bestScore = score;
                best = a;
            }
        }
        if (best == null) {
            throw new IOException("YouTube gave no sound-only stream");
        }
        int kbps = Math.max(best.getAverageBitrate(), best.getBitrate()) / 1000;
        return new String[]{best.getContent(), String.valueOf(best.getItag()), String.valueOf(kbps)};
    }

    /**
     * Streams for the in-app mini player (2026-12-10): {video (<= 720p), audio or null when the video
     * stream already has sound}. Fresh addresses every time (they expire after some hours).
     */
    public static String[] miniPlayerStreams(String url) throws IOException {
        Streams s = streams(url, "video:720:mp4");
        return new String[]{s.videoUrl, s.audioUrl};
    }

    public static Video load(String url) throws IOException {
        StreamInfo info = info(url);
        Video out = new Video();
        out.title = info.getName();
        int w = Integer.MIN_VALUE;
        for (Image i : info.getThumbnails()) {
            if (i.getWidth() >= w) {
                w = i.getWidth();
                out.thumbnail = i.getUrl();
            }
        }
        for (Map.Entry<Integer, VideoStream> e : byHeight(info).entrySet()) {
            if (audio(info, container(e.getValue()).equals("webm")) == null) continue;
            Quality q = new Quality();
            q.key = "video:" + e.getKey() + ":" + container(e.getValue());
            q.label = e.getKey() + "p (" + container(e.getValue()) + ")";
            out.qualities.add(q);
        }
        if (out.qualities.isEmpty()) {
            for (VideoStream v : info.getVideoStreams()) {
                if (!direct(v)) continue;
                Quality q = new Quality();
                q.key = "muxed:" + height(v) + ":" + container(v);
                q.label = height(v) + "p";
                out.qualities.add(q);
            }
        }
        if (audio(info, false) != null) {
            Quality q = new Quality();
            q.key = "audio";
            q.label = "Audio only (m4a)";
            out.qualities.add(q);
        }
        if (out.qualities.isEmpty()) {
            throw new IOException("No downloadable stream found (live, private or age-restricted video?)");
        }
        return out;
    }

    /**
     * Fresh addresses for a choice (they expire after some hours). For playlists the choice may be a
     * height the video does not have: the nearest lower one is used.
     */
    static Streams streams(String url, String choice) throws IOException {
        StreamInfo info = info(url);
        Streams s = new Streams();
        if (choice.equals("audio")) {
            AudioStream a = audio(info, false);
            if (a == null) throw new IOException("No m4a audio for this video");
            s.audioUrl = a.getContent();
            return s;
        }
        String[] c = choice.split(":");
        int want = Integer.parseInt(c[1]);
        if (!c[0].equals("muxed")) {
            VideoStream pick = null;
            for (VideoStream v : byHeight(info).values()) {
                pick = v;
                if (height(v) <= want) break;
            }
            if (pick != null) {
                AudioStream a = audio(info, container(pick).equals("webm"));
                if (a != null) {
                    s.webm = container(pick).equals("webm");
                    s.videoUrl = pick.getContent();
                    s.audioUrl = a.getContent();
                    return s;
                }
            }
        }
        VideoStream pick = null;
        for (VideoStream v : info.getVideoStreams()) {
            if (direct(v) && (pick == null || (height(v) <= want && height(v) > height(pick)))) pick = v;
        }
        if (pick == null) throw new IOException("This quality is no longer offered");
        s.videoUrl = pick.getContent();
        return s;
    }

    public static List<Entry> playlist(String url) throws IOException {
        init();
        List<Entry> out = new ArrayList<>();
        try {
            PlaylistInfo p = PlaylistInfo.getInfo(ServiceList.YouTube, url);
            add(out, p.getRelatedItems());
            Page next = p.getNextPage();
            while (Page.isValid(next) && out.size() < 500) {
                ListExtractor.InfoItemsPage<StreamInfoItem> more = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, next);
                add(out, more.getItems());
                next = more.getNextPage();
            }
        } catch (Exception e) {
            if (out.isEmpty()) throw new IOException("Couldn't read the playlist: " + e.getMessage(), e);
        }
        return out;
    }

    private static void add(List<Entry> out, List<StreamInfoItem> items) {
        for (StreamInfoItem i : items) {
            Entry e = new Entry();
            e.title = i.getName();
            e.url = i.getUrl();
            out.add(e);
        }
    }

    private static final class Net extends Downloader {
        @Override
        public Response execute(Request request) throws IOException, ReCaptchaException {
            HttpURLConnection c = (HttpURLConnection) new URL(request.url()).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestMethod(request.httpMethod());
            c.setRequestProperty("User-Agent", UA);
            for (Map.Entry<String, List<String>> h : request.headers().entrySet()) {
                boolean first = true;
                for (String v : h.getValue()) {
                    if (first) c.setRequestProperty(h.getKey(), v);
                    else c.addRequestProperty(h.getKey(), v);
                    first = false;
                }
            }
            if (request.dataToSend() != null) {
                c.setDoOutput(true);
                try (OutputStream o = c.getOutputStream()) {
                    o.write(request.dataToSend());
                }
            }
            int code = c.getResponseCode();
            if (code == 429) {
                throw new ReCaptchaException("YouTube asks for a captcha (too many requests)", request.url());
            }
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                try (InputStream i = in) {
                    Storage.copy(i, body);
                }
            }
            Map<String, List<String>> headers = new LinkedHashMap<>(c.getHeaderFields());
            headers.remove(null);
            return new Response(code, c.getResponseMessage(), headers, body.toString("UTF-8"), c.getURL().toString());
        }
    }
}

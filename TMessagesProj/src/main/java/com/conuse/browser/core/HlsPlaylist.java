/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The little of HLS (.m3u8) needed to save a stream: variants of a master list, segments of a media list (pure). */
public final class HlsPlaylist {

    public static final class Variant {
        public String url;
        public int height;
        public long bandwidth;
    }

    public final List<Variant> variants = new ArrayList<>();
    public final List<String> segments = new ArrayList<>();
    /** fMP4 initialisation segment, or null for MPEG-TS. */
    public String init;
    /** Why this stream cannot be saved, or null. */
    public String unsupported;

    private static final Pattern RESOLUTION = Pattern.compile("RESOLUTION=\\d+x(\\d+)");
    private static final Pattern BANDWIDTH = Pattern.compile("[:,]BANDWIDTH=(\\d+)");
    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]*)\"");

    public static HlsPlaylist parse(String baseUrl, String text) {
        HlsPlaylist p = new HlsPlaylist();
        if (text == null || !text.startsWith("#EXTM3U")) {
            p.unsupported = "This is not a video stream list.";
            return p;
        }
        Variant pending = null;
        boolean ended = false;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                pending = new Variant();
                Matcher r = RESOLUTION.matcher(line);
                if (r.find()) {
                    pending.height = Integer.parseInt(r.group(1));
                }
                Matcher b = BANDWIDTH.matcher(line);
                if (b.find()) {
                    pending.bandwidth = Long.parseLong(b.group(1));
                }
            } else if (line.startsWith("#EXT-X-KEY") && !line.contains("METHOD=NONE")) {
                p.unsupported = "This stream is encrypted.";
            } else if (line.startsWith("#EXT-X-BYTERANGE")) {
                p.unsupported = "This kind of stream (byte ranges) isn't supported.";
            } else if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO") && line.contains("URI=")) {
                p.unsupported = "This stream keeps sound and picture apart, which isn't supported.";
            } else if (line.startsWith("#EXT-X-MAP")) {
                Matcher u = URI_ATTR.matcher(line);
                if (u.find()) {
                    p.init = resolve(baseUrl, u.group(1));
                }
            } else if (line.startsWith("#EXT-X-ENDLIST")) {
                ended = true;
            } else if (!line.startsWith("#")) {
                if (pending != null) {
                    pending.url = resolve(baseUrl, line);
                    p.variants.add(pending);
                    pending = null;
                } else {
                    p.segments.add(resolve(baseUrl, line));
                }
            }
        }
        if (p.variants.isEmpty() && p.unsupported == null) {
            if (p.segments.isEmpty()) {
                p.unsupported = "The stream list is empty.";
            } else if (!ended) {
                p.unsupported = "This is a live stream; it has no end to download.";
            }
        }
        return p;
    }

    private static String resolve(String base, String ref) {
        try {
            return URI.create(base).resolve(ref).toString();
        } catch (IllegalArgumentException e) {
            return ref;
        }
    }
}

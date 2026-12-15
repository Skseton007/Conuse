/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Joins a picture-only file and a sound-only file without re-encoding (Android's MediaMuxer). */
final class Mux {

    private Mux() {
    }

    static void join(File video, File audio, File out, boolean webm) throws IOException {
        MediaExtractor v = new MediaExtractor();
        MediaExtractor a = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            v.setDataSource(video.getAbsolutePath());
            a.setDataSource(audio.getAbsolutePath());
            muxer = new MediaMuxer(out.getAbsolutePath(), webm ? MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM : MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int vOut = muxer.addTrack(select(v, "video/"));
            int aOut = muxer.addTrack(select(a, "audio/"));
            muxer.start();
            copy(v, muxer, vOut);
            copy(a, muxer, aOut);
            muxer.stop();
        } catch (RuntimeException e) {
            throw new IOException("This phone can't join this picture and sound format. Try a lower quality.", e);
        } finally {
            v.release();
            a.release();
            if (muxer != null) {
                try {
                    muxer.release();
                } catch (RuntimeException ignore) {
                }
            }
        }
    }

    /** Copies every picture and sound track of {@code in} into an MP4 file. */
    static void remux(File in, File out) throws IOException {
        MediaExtractor e = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            e.setDataSource(in.getAbsolutePath());
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int[] map = new int[e.getTrackCount()];
            int used = 0;
            for (int i = 0; i < map.length; i++) {
                MediaFormat f = e.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                map[i] = -1;
                if (mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))) {
                    map[i] = muxer.addTrack(f);
                    e.selectTrack(i);
                    used++;
                }
            }
            if (used == 0) throw new IOException("No picture or sound found");
            muxer.start();
            ByteBuffer buffer = ByteBuffer.allocate(8 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int size;
            while ((size = e.readSampleData(buffer, 0)) >= 0) {
                int track = map[e.getSampleTrackIndex()];
                if (track >= 0) {
                    info.set(0, size, e.getSampleTime(), (e.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    muxer.writeSampleData(track, buffer, info);
                }
                e.advance();
            }
            muxer.stop();
        } catch (RuntimeException x) {
            throw new IOException("Couldn't convert the stream", x);
        } finally {
            e.release();
            if (muxer != null) {
                try {
                    muxer.release();
                } catch (RuntimeException ignore) {
                }
            }
        }
    }

    private static MediaFormat select(MediaExtractor e, String prefix) throws IOException {
        for (int i = 0; i < e.getTrackCount(); i++) {
            MediaFormat f = e.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) {
                e.selectTrack(i);
                return f;
            }
        }
        throw new IOException("A downloaded stream has no " + prefix + " track");
    }

    private static void copy(MediaExtractor from, MediaMuxer to, int track) {
        ByteBuffer buffer = ByteBuffer.allocate(8 * 1024 * 1024);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int size = from.readSampleData(buffer, 0);
            if (size < 0) {
                break;
            }
            info.set(0, size, from.getSampleTime(), (from.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            to.writeSampleData(track, buffer, info);
            from.advance();
        }
    }
}

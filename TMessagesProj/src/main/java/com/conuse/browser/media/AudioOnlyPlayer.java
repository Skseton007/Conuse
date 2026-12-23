/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.media;

import android.content.Context;
import android.net.Uri;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import com.conuse.browser.downloads.YouTube;
import com.conuse.browser.engine.gecko.GeckoEngine;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

/**
 * Real "Audio only" for YouTube (update Phase 9.3): the page's video is paused and held, and the
 * app plays YouTube's sound-only stream (about 128 kbps) itself, so no picture data is downloaded.
 * Plays in the background through {@link MediaCenter} / {@link MediaPlayService}. Turning it off
 * hands the position back to the page, which plays on in its normal (auto) quality.
 */
public final class AudioOnlyPlayer {

    private static AudioOnlyPlayer current;

    private final GeckoEngine engine;
    private final String pageUrl;
    private ExoPlayer player;
    private boolean released;
    public String kbps = "";
    /** Mini player (2026-12-10): picture + sound in the app's floating window; the page may go elsewhere. */
    private boolean mini;
    private android.view.TextureView surfaceView;
    private Runnable onEnded;

    private AudioOnlyPlayer(GeckoEngine engine, String pageUrl) {
        this.engine = engine;
        this.pageUrl = pageUrl;
    }

    public static AudioOnlyPlayer current() {
        return current;
    }

    public static boolean activeFor(GeckoEngine e) {
        return current != null && current.engine == e;
    }

    /** The app's own player is really playing for this tab, not just open and paused. */
    public static boolean playingFor(GeckoEngine e) {
        return activeFor(e) && current.isPlaying();
    }

    /** Where the app's own player stands for this tab, in seconds (0 = none). */
    public static double positionFor(GeckoEngine e) {
        return activeFor(e) && current.player != null ? current.player.getCurrentPosition() / 1000.0 : 0;
    }

    /** Sound-only playback (not the mini player) for this tab. */
    public static boolean audioOnlyFor(GeckoEngine e) {
        return activeFor(e) && !current.mini;
    }

    public static boolean miniActive() {
        return current != null && current.mini;
    }

    public boolean isMini() {
        return mini;
    }

    public GeckoEngine engine() {
        return engine;
    }

    public String pageUrl() {
        return pageUrl;
    }

    /**
     * Starts the mini player: {@code pageUrl}'s video (<= 720p) at {@code seconds} into {@code view}.
     * {@code failed} runs on the UI thread when it can't; {@code ended} when the video finishes.
     */
    public static void startMini(GeckoEngine engine, String pageUrl, double seconds, android.view.TextureView view,
                                 Runnable failed, Runnable ended) {
        stopCurrent(false);
        AudioOnlyPlayer p = new AudioOnlyPlayer(engine, pageUrl);
        p.mini = true;
        p.surfaceView = view;
        p.onEnded = ended;
        current = p;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                String[] s = YouTube.miniPlayerStreams(pageUrl);
                AndroidUtilities.runOnUIThread(() -> p.playMini(s[0], s[1], seconds, failed));
            } catch (Exception e) {
                FileLog.e(e);
                AndroidUtilities.runOnUIThread(() -> {
                    if (current == p) current = null;
                    if (failed != null) failed.run();
                });
            }
        });
    }

    private void playMini(String videoUrl, String audioUrl, double seconds, Runnable failed) {
        if (current != this || released || videoUrl == null) {
            if (videoUrl == null && current == this) {
                current = null;
                if (failed != null) failed.run();
            }
            return;
        }
        Context c = ApplicationLoader.applicationContext;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0")
                .setAllowCrossProtocolRedirects(true);
        player = new ExoPlayer.Builder(c)
                .setMediaSourceFactory(new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(http))
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setPlaybackSpeed(engine.videoSpeed());
        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                MediaCenter.get().onAudioOnlyState();
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) {
                    MediaCenter.get().onAudioOnlyState();
                    if (onEnded != null) onEnded.run();
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                FileLog.e(error);
                if (current == AudioOnlyPlayer.this && failed != null) {
                    failed.run();
                }
            }
        });
        ProgressiveMediaSource.Factory f = new ProgressiveMediaSource.Factory(http);
        androidx.media3.exoplayer.source.MediaSource video = f.createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)));
        if (audioUrl != null) {
            androidx.media3.exoplayer.source.MediaSource audio = f.createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)));
            player.setMediaSource(new androidx.media3.exoplayer.source.MergingMediaSource(true, video, audio));
        } else {
            player.setMediaSource(video);
        }
        if (surfaceView != null) {
            player.setVideoTextureView(surfaceView);
        }
        player.seekTo((long) (Math.max(0, seconds) * 1000));
        player.prepare();
        player.play();
        MediaCenter.get().onAudioOnlyState();
    }

    /**
     * Battery: while the mini player can't be seen (browser hidden, app in the background) its picture is
     * not decoded, only the sound plays; shown again = picture back.
     */
    public void setPictureVisible(boolean visible) {
        if (player == null || !mini) return;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !visible).build());
    }

    public void setSurfaceView(android.view.TextureView view) {
        surfaceView = view;
        if (player != null) {
            if (view != null) player.setVideoTextureView(view);
            else player.clearVideoSurface();
        }
    }

    /** Starts sound-only playback of {@code pageUrl} at {@code seconds}. Calls {@code failed} on the UI thread when it can't. */
    public static void start(GeckoEngine engine, String pageUrl, double seconds, Runnable failed) {
        stopCurrent(false);
        AudioOnlyPlayer p = new AudioOnlyPlayer(engine, pageUrl);
        current = p;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                String[] s = YouTube.audioOnlyStream(pageUrl);
                AndroidUtilities.runOnUIThread(() -> p.play(s[0], s[2], seconds, failed));
            } catch (Exception e) {
                FileLog.e(e);
                AndroidUtilities.runOnUIThread(() -> {
                    if (current == p) current = null;
                    if (failed != null) failed.run();
                });
            }
        });
    }

    private void play(String streamUrl, String kbps, double seconds, Runnable failed) {
        if (current != this || released) {
            return;
        }
        this.kbps = kbps;
        Context c = ApplicationLoader.applicationContext;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0")
                .setAllowCrossProtocolRedirects(true);
        player = new ExoPlayer.Builder(c)
                .setMediaSourceFactory(new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(http))
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
        player.setPlaybackSpeed(engine.videoSpeed());
        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                MediaCenter.get().onAudioOnlyState();
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) {
                    MediaCenter.get().onAudioOnlyState();
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                FileLog.e(error);
                if (current == AudioOnlyPlayer.this && failed != null) {
                    failed.run();
                }
            }
        });
        player.setMediaSource(new ProgressiveMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(Uri.parse(streamUrl))));
        player.seekTo((long) (Math.max(0, seconds) * 1000));
        player.prepare();
        player.play();
        MediaCenter.get().onAudioOnlyState();
        engine.onAudioOnlyChanged();
    }

    public boolean isPlaying() {
        return player != null && player.isPlaying();
    }

    public double positionSeconds() {
        return player == null ? 0 : player.getCurrentPosition() / 1000.0;
    }

    public double durationSeconds() {
        return player == null || player.getDuration() == C.TIME_UNSET ? 0 : player.getDuration() / 1000.0;
    }

    public void play() {
        if (player != null) player.play();
    }

    public void pause() {
        if (player != null) player.pause();
    }

    public void seekTo(double seconds) {
        if (player != null) player.seekTo((long) (Math.max(0, seconds) * 1000));
    }

    public void setSpeed(float speed) {
        if (player != null) player.setPlaybackSpeed(speed);
    }

    /** Stops sound-only playback; returns the position in seconds (or -1 if nothing was playing). */
    private double release() {
        released = true;
        double pos = -1;
        if (player != null) {
            pos = positionSeconds();
            player.release();
            player = null;
        }
        return pos;
    }

    /**
     * Ends sound-only playback. With {@code resumeVideo} the page's video continues from the same
     * position in normal quality.
     */
    public static void stopCurrent(boolean resumeVideo) {
        stopAndGetPosition(resumeVideo);
    }

    /** Like {@link #stopCurrent} but returns the position in seconds (-1 = nothing played). */
    public static double stopAndGetPosition(boolean resumeVideo) {
        AudioOnlyPlayer p = current;
        if (p == null) {
            return -1;
        }
        current = null;
        double pos = p.release();
        if (resumeVideo && !p.mini) {
            p.engine.resumeVideoAt(pos);
        }
        MediaCenter.get().onAudioOnlyState();
        p.engine.onAudioOnlyChanged();
        if (p.mini) {
            MediaCenter.get().onMiniClosed(); // decoder released above; notification and service go too
        }
        if (p.mini && miniListener != null) {
            miniListener.run(); // the screen removes the floating window
        }
        return pos;
    }

    /** The browser screen: told when the mini player stops for any reason. */
    public static Runnable miniListener;

    /** The engine (tab) is gone: stop without touching its page. */
    public static void onEngineClosed(GeckoEngine e) {
        if (activeFor(e)) {
            stopCurrent(false);
        }
    }
}

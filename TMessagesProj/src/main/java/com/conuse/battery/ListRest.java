/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.battery;

import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

import org.telegram.messenger.ImageReceiver;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedFileDrawable;
import org.telegram.ui.Components.RLottieDrawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Small moving things of the chat list (animated emoji in the rows, the glow of the shop button) rest when
 * nobody has touched Conuse for {@link #REST_AFTER_MS}, and go on with the next touch (2026-12-23).
 *
 * Why: a chat list that was only lying open used 85 % of a processor core, because every emoji frame draws its
 * whole row again and the glow the whole window. An emoji drawable that is not drawn for ten ticks stops
 * decoding by itself and starts again when it is drawn, so holding back the redraw is all that is needed.
 *
 * Main thread only, like View.invalidate().
 */
public final class ListRest {

    private static final long REST_AFTER_MS = 20_000;

    private static long lastTouch = SystemClock.uptimeMillis();
    /** Rows and drawables to draw again at the next touch (identity keys, never kept alive by this). */
    private static final Set<Object> waiting = Collections.newSetFromMap(new WeakHashMap<>());

    private ListRest() {
    }

    public static boolean resting() {
        return SystemClock.uptimeMillis() - lastTouch > REST_AFTER_MS;
    }

    /** A touch, a key, or a screen that came to the front. */
    public static void wake() {
        lastTouch = SystemClock.uptimeMillis();
        if (waiting.isEmpty()) {
            return;
        }
        ArrayList<Object> all = new ArrayList<>(waiting);
        waiting.clear();
        for (Object o : all) {
            if (o instanceof View) {
                ((View) o).invalidate();
            } else if (o instanceof Drawable) {
                ((Drawable) o).invalidateSelf();
            }
        }
    }

    /** Draw this view or drawable again at the next touch. */
    public static void waitForTouch(Object viewOrDrawable) {
        waiting.add(viewOrDrawable);
    }

    /**
     * True = do not draw this chat row for the emoji's next frame. Only an emoji that is loaded and fully
     * faded in is held, so a new message never shows an empty or half visible one.
     */
    public static boolean holdRow(View row, AnimatedEmojiDrawable emoji) {
        if (!(row instanceof DialogCell) || !resting() || emoji == null) {
            return false;
        }
        ImageReceiver image = emoji.getImageReceiver();
        if (image == null || image.getCurrentAlpha() < 1f) {
            return false;
        }
        RLottieDrawable lottie = image.getLottieAnimation();
        AnimatedFileDrawable video = image.getAnimation();
        boolean playing = lottie != null && lottie.isRunning() && lottie.hasBitmap()
                || video != null && video.isRunning() && video.hasBitmap();
        if (playing) {
            waitForTouch(row);
        }
        return playing;
    }
}

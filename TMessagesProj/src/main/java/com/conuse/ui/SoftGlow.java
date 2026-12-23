/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

import com.conuse.battery.ListRest;

import org.telegram.messenger.utils.Choreographer60FpsContent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * A very soft "breathing" glow behind a button (Course Store). No blinking, no size jump: a faint
 * halo slowly fades in and out (2.8 s per breath).
 *
 * Battery: it redraws about 15 times a second and only while it is actually drawn. The next frame is
 * asked for from draw() itself, so when the screen is hidden (another app, a chat on top, screen off)
 * nothing is drawn and the loop stops by itself. It also rests while nobody touches Conuse (ListRest).
 * With Android's "Remove animations" it stays still.
 */
public final class SoftGlow {

    /** Put in a Settings row's UItem.object to give that row's icon the glow. */
    public static final Object ROW_TAG = new Object();

    private static final long PERIOD_MS = 2800;
    private static final long FRAME_MS = 66;
    private static final float GRADIENT_RADIUS = 100f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private long start = SystemClock.uptimeMillis();
    private boolean rested;
    private int color;

    public SoftGlow(int color) {
        setColor(color);
    }

    public void setColor(int color) {
        if (this.color == color && paint.getShader() != null) {
            return;
        }
        this.color = color;
        int solid = color | 0xFF000000;
        int clear = solid & 0x00FFFFFF;
        paint.setShader(new RadialGradient(0, 0, GRADIENT_RADIUS, new int[]{solid, (solid & 0x00FFFFFF) | 0x66000000, clear},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
    }

    public static boolean animationsOn() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    /** 0..1, smooth (cosine) breath. */
    private float level() {
        if (!animationsOn()) {
            return 0.5f;
        }
        if (rested) { // go on from the faintest point, no jump
            rested = false;
            start = SystemClock.uptimeMillis();
        }
        float phase = ((SystemClock.uptimeMillis() - start) % PERIOD_MS) / (float) PERIOD_MS;
        return 0.5f - 0.5f * (float) Math.cos(phase * 2 * Math.PI);
    }

    /**
     * Draws the halo centred at (cx, cy). baseRadius = the button's own half size; the halo reaches a
     * few dp beyond it.
     */
    public void draw(Canvas canvas, float cx, float cy, float baseRadius, float maxAlpha) {
        float s = level();
        float radius = baseRadius + dp(5) + dp(3) * s;
        matrix.setScale(radius / GRADIENT_RADIUS, radius / GRADIENT_RADIUS);
        matrix.postTranslate(cx, cy);
        paint.getShader().setLocalMatrix(matrix);
        paint.setAlpha((int) (255 * maxAlpha * (0.35f + 0.65f * s)));
        canvas.drawCircle(cx, cy, radius, paint);
    }

    /** Asks the view for the next frame (call at the end of its draw). */
    public void nextFrame(View view) {
        if (!animationsOn()) {
            return;
        }
        if (canRest()) {
            ListRest.waitForTouch(view);
        } else {
            view.postInvalidateDelayed(FRAME_MS);
        }
    }

    /** Nobody touches the screen: the breath ends at its faintest point and goes on with the next touch. */
    private boolean canRest() {
        rested = level() < 0.05f && ListRest.resting();
        return rested;
    }

    /** An icon with the glow behind it (top bar button). */
    public static final class IconDrawable extends Drawable {
        private final Drawable icon;
        private final SoftGlow glow;
        private final Runnable tick = this::invalidateSelf;

        public IconDrawable(Drawable icon, int glowColor) {
            this.icon = icon;
            this.glow = new SoftGlow(glowColor);
        }

        public void setGlowColor(int color) {
            glow.setColor(color);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            android.graphics.Rect b = getBounds();
            glow.draw(canvas, b.exactCenterX(), b.exactCenterY(), Math.min(b.width(), b.height()) / 2f, 0.55f);
            icon.setBounds(b);
            icon.draw(canvas);
            if (!animationsOn()) {
                return;
            }
            Choreographer60FpsContent frames = Choreographer60FpsContent.getInstance();
            unscheduleSelf(tick);
            frames.removeFrameCallbackOnce(tick);
            if (glow.canRest()) {
                ListRest.waitForTouch(this);
            } else if (frames.isAnimating()) {
                frames.addFrameCallbackOnce(tick, 15); // in a frame that is drawn anyway (emoji), not an extra one
            } else {
                scheduleSelf(tick, SystemClock.uptimeMillis() + FRAME_MS);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return icon.getIntrinsicWidth();
        }

        @Override
        public int getIntrinsicHeight() {
            return icon.getIntrinsicHeight();
        }

        @Override
        public void setAlpha(int alpha) {
            icon.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            icon.setColorFilter(colorFilter); // tint only the icon; the glow keeps its own colour
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}

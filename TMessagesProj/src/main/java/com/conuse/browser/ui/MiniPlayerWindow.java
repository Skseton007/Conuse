/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.conuse.browser.media.AudioOnlyPlayer;

import org.telegram.ui.Components.LayoutHelper;

/**
 * The in-app floating mini player (2026-12-10, user request): the video keeps playing in a small window
 * while the page goes back to the YouTube feed, so the user can scroll and pick another video.
 * Tap = play/pause, ✕ = close (stops and frees the decoder), ⤢ = back to the video's page at the same
 * time. Drag to move. When the user leaves the app the window fills the screen for Android's
 * picture-in-picture (see BrowserHostActivity).
 */
final class MiniPlayerWindow {

    interface Host {
        void onMiniClose();

        void onMiniExpand();
    }

    private final FrameLayout parent;
    private final FrameLayout box;
    private final TextureView surface;
    private final View controls;
    private final boolean portrait;
    private boolean filled;

    @SuppressLint("ClickableViewAccessibility")
    MiniPlayerWindow(FrameLayout parent, boolean portrait, Host host) {
        this.parent = parent;
        this.portrait = portrait;
        android.content.Context c = parent.getContext();
        box = new FrameLayout(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setCornerRadius(dp(10));
        box.setBackground(bg);
        box.setClipToOutline(true);
        box.setElevation(dp(8));
        surface = new TextureView(c); // a SurfaceView ended up behind Gecko's own surface (picture invisible)
        box.addView(surface, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));

        FrameLayout bar = new FrameLayout(c);
        bar.addView(button(c, android.R.drawable.ic_menu_close_clear_cancel, "Close popup player", v -> host.onMiniClose()),
                LayoutHelper.createFrame(36, 36, Gravity.TOP | Gravity.END));
        bar.addView(button(c, android.R.drawable.ic_menu_zoom, "Open the video", v -> host.onMiniExpand()),
                LayoutHelper.createFrame(36, 36, Gravity.TOP | Gravity.START));
        controls = bar;
        box.addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        // tap = play/pause, drag = move
        float[] down = new float[4];
        box.setOnTouchListener((v, e) -> {
            if (filled) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    down[2] = box.getTranslationX();
                    down[3] = box.getTranslationY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    box.setTranslationX(down[2] + e.getRawX() - down[0]);
                    box.setTranslationY(down[3] + e.getRawY() - down[1]);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (Math.abs(e.getRawX() - down[0]) < dp(8) && Math.abs(e.getRawY() - down[1]) < dp(8)) {
                        AudioOnlyPlayer p = AudioOnlyPlayer.current();
                        if (p != null && p.isMini()) {
                            if (p.isPlaying()) p.pause();
                            else p.play();
                        }
                    } else {
                        keepInside();
                    }
                    return true;
            }
            return false;
        });
        parent.addView(box, smallParams());
    }

    private static ImageView button(android.content.Context c, int icon, String label, View.OnClickListener click) {
        ImageView b = new ImageView(c);
        b.setImageResource(icon);
        b.setColorFilter(Color.WHITE);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(6), dp(6), dp(6), dp(6));
        b.setContentDescription(label);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x66000000);
        b.setBackground(bg);
        b.setOnClickListener(click);
        return b;
    }

    private FrameLayout.LayoutParams smallParams() {
        int w = portrait ? 120 : 220;
        int h = portrait ? 213 : 124;
        return LayoutHelper.createFrame(w, h, Gravity.BOTTOM | Gravity.END, 0, 0, 12, 76);
    }

    private void keepInside() {
        float maxX = 0, minX = -(parent.getWidth() - box.getWidth() - dp(12));
        float maxY = dp(64), minY = -(parent.getHeight() - box.getHeight() - dp(76) - dp(24));
        box.setTranslationX(Math.max(minX, Math.min(maxX, box.getTranslationX())));
        box.setTranslationY(Math.max(minY, Math.min(maxY, box.getTranslationY())));
    }

    TextureView surface() {
        return surface;
    }

    boolean isPortrait() {
        return portrait;
    }

    /** Fills the screen (for Android's picture-in-picture) or goes back to the small window. */
    void setFilled(boolean fill) {
        filled = fill;
        controls.setVisibility(fill ? View.GONE : View.VISIBLE);
        if (fill) {
            box.setTranslationX(0);
            box.setTranslationY(0);
            box.setLayoutParams(LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        } else {
            box.setLayoutParams(smallParams());
        }
        box.bringToFront();
    }

    void remove() {
        parent.removeView(box);
    }
}

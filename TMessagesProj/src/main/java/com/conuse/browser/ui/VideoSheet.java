/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.conuse.browser.engine.gecko.GeckoEngine;
import com.conuse.browser.media.MediaCenter;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;

/** Controls for the video on the current page: speed, loop, audio only, rotate, popup player, sleep timer. */
final class VideoSheet extends Dialog {

    private static final float[] SPEEDS = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f};

    private final BrowserHostActivity host;
    private final GeckoEngine engine;
    private LinearLayout box;

    VideoSheet(BrowserHostActivity host, GeckoEngine engine) {
        super(host, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        this.host = host;
        this.engine = engine;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        bg.setColor(Theme.getColor(Theme.key_dialogBackground));
        box.setBackground(bg);
        box.setPadding(0, dp(12), 0, dp(12));
        ScrollView scroll = new ScrollView(host);
        scroll.addView(box);
        setContentView(scroll);
        Window w = getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
        setCanceledOnTouchOutside(true);
        build();
    }

    private void build() {
        box.removeAllViews();
        boolean streaming = engine.audioOnlyStreaming();
        boolean playing = streaming ? MediaCenter.get().isPlaying() : engine.isVideoPlaying();
        item(playing ? "Pause" : "Play", playing ? "Stops until you press Play" : "Keeps playing in the background until you pause it", () -> {
            if (streaming) {
                if (playing) MediaCenter.get().pause(); else MediaCenter.get().play();
            } else {
                engine.videoCommand(playing ? "pause" : "play");
            }
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                if (isShowing()) build();
            }, 500);
        });
        item("Quality", streaming ? "Audio only is on (sound only)" : "Choose the video quality this site offers", () -> {
            if (streaming) {
                android.widget.Toast.makeText(host, "Turn off Audio only to choose a video quality", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            pick(true);
        });
        item("Captions", "Subtitles this video offers", () -> pick(false));
        title("Playback speed");
        // two rows so every speed (2x and 2.5x too) is one tap away
        LinearLayout chips = null;
        for (int i = 0; i < SPEEDS.length; i++) {
            if (i % 5 == 0) {
                chips = new LinearLayout(host);
                chips.setPadding(dp(14), 0, dp(14), dp(8));
                box.addView(chips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }
            float s = SPEEDS[i];
            boolean on = Math.abs(engine.videoSpeed() - s) < 0.01f;
            chips.addView(chip((s == (int) s ? String.valueOf((int) s) : String.valueOf(s)) + "x", on, () -> {
                engine.setVideoSpeed(s);
                build();
            }), LayoutHelper.createLinear(0, 36, 1f, 4, 0, 4, 0));
        }
        chips.addView(new android.view.View(host), LayoutHelper.createLinear(0, 1, 1f, 4, 0, 4, 0));

        toggle("Loop", "Play this video again and again", engine.videoLoop(), engine::setVideoLoop);
        toggle("Audio only", "Plays sound only and saves mobile data. Video returns in high quality when you turn this off.", engine.videoAudioOnly(), engine::setVideoAudioOnly);

        item("Popup player", "Small resizable window over other apps; tap it to come back", () -> {
            dismiss();
            host.enterPopup();
        });
        item("Rotate", "Turns only the browser, not the rest of the app", () -> {
            dismiss();
            host.rotateVideo();
        });
        item("Sleep timer", MediaCenter.get().sleepLabel(), this::sleepDialog);
    }

    /** Quality or captions list, as the page gives it. */
    private void pick(boolean quality) {
        android.widget.Toast wait = android.widget.Toast.makeText(host, "Reading the list…", android.widget.Toast.LENGTH_SHORT);
        wait.show();
        engine.videoInfo(info -> {
            wait.cancel();
            if (!isShowing() || host.isFinishing()) {
                return;
            }
            org.json.JSONArray a = info == null ? null : info.optJSONArray(quality ? "qualities" : "captions");
            if (a == null || a.length() == 0) {
                android.widget.Toast.makeText(host, quality
                        ? "This site doesn't offer a quality choice here (it picks the quality itself)"
                        : "This video has no captions", android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            String cur = info.optString(quality ? "quality" : "caption");
            java.util.List<String> ids = new java.util.ArrayList<>();
            java.util.List<CharSequence> labels = new java.util.ArrayList<>();
            if (!quality) {
                ids.add("");
                labels.add("Off");
            }
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                ids.add(o.optString("id"));
                labels.add(o.optString("label"));
            }
            int checked = Math.max(0, ids.indexOf(cur));
            if (quality && !ids.contains(cur)) checked = Math.max(0, ids.indexOf("auto"));
            CharSequence[] shown = new CharSequence[labels.size()];
            for (int i = 0; i < shown.length; i++) {
                shown[i] = (i == checked ? "✓  " : "     ") + labels.get(i);
            }
            new AlertDialog.Builder(host)
                    .setTitle(quality ? "Video quality" : "Captions")
                    .setItems(shown, (d, which) -> {
                        engine.videoCommand(quality ? "quality" : "caption", ids.get(which));
                        android.widget.Toast.makeText(host, (quality ? "Quality: " : "Captions: ") + labels.get(which), android.widget.Toast.LENGTH_SHORT).show();
                    })
                    .show();
        });
    }

    private void sleepDialog() {
        CharSequence[] items = {"Off", "At end of video", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "Custom…"};
        new AlertDialog.Builder(host)
                .setTitle("Sleep timer")
                .setItems(items, (d, which) -> {
                    MediaCenter c = MediaCenter.get();
                    if (which == 0) c.cancelSleep();
                    else if (which == 1) c.sleepAtEndOfVideo(engine);
                    else if (which < 6) c.sleepAfter(15 * (which - 1));
                    else {
                        askMinutes(host, "Stop after how many minutes?", c::sleepAfter);
                        dismiss();
                        return;
                    }
                    build();
                })
                .show();
    }

    interface Minutes {
        void set(int minutes);
    }

    static void askMinutes(android.app.Activity a, String title, Minutes done) {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("Minutes");
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        LinearLayout wrap = new LinearLayout(a);
        wrap.setPadding(dp(22), dp(4), dp(22), 0);
        wrap.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("OK", (d, w) -> {
                    try {
                        int m = Integer.parseInt(e.getText().toString().trim());
                        if (m > 0 && m <= 24 * 60) done.set(m);
                    } catch (NumberFormatException ignore) {
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void title(String text) {
        TextView t = new TextView(host);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTypeface(AndroidUtilities.bold());
        t.setTextColor(Theme.getColor(Theme.key_dialogTextBlue2));
        t.setPadding(dp(21), dp(4), dp(21), dp(8));
        box.addView(t);
    }

    private TextView chip(String text, boolean on, Runnable click) {
        TextView t = new TextView(host);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTextColor(on ? 0xffffffff : Theme.getColor(Theme.key_dialogTextBlack));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(18));
        g.setColor(on ? Theme.getColor(Theme.key_featuredStickers_addButton) : Theme.getColor(Theme.key_windowBackgroundGray));
        t.setBackground(g);
        t.setOnClickListener(v -> click.run());
        return t;
    }

    private void toggle(String name, String sub, boolean on, ScreenActivity.Toggle set) {
        TextCheckCell cell = new TextCheckCell(host);
        cell.setTextAndValueAndCheck(name, sub, on, true, true);
        cell.setBackground(Theme.getSelectorDrawable(false));
        cell.setOnClickListener(v -> {
            boolean now = !cell.isChecked();
            cell.setChecked(now);
            set.set(now);
        });
        box.addView(cell);
    }

    private void item(String name, String sub, Runnable click) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(21), dp(9), dp(21), dp(9));
        row.setBackground(Theme.getSelectorDrawable(false));
        TextView a = new TextView(host);
        a.setText(name);
        a.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        a.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        row.addView(a);
        TextView b = new TextView(host);
        b.setText(sub);
        b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        b.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        row.addView(b);
        row.setOnClickListener(v -> click.run());
        box.addView(row);
    }
}

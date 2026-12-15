/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import com.conuse.ui.Ui;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.ai.AiSettings;
import com.conuse.ai.InstructionsChat;
import com.conuse.ai.core.PromptBuilder;
import com.conuse.ai.core.TalkLanguages;
import com.conuse.ai.provider.AiKeys;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * AI instructions ("training"), rebuilt 2026-12-10 as a two-way talk.
 *
 * The owner types or speaks; the AI answers in text (and aloud in voice mode), repeats what it
 * understood, asks when something is unclear and warns about clashes or risky rules. It keeps a draft
 * of the full instructions; the draft is saved ONLY when the owner says yes ("haan / save") to the AI's
 * offer or taps Save. Saved = the same "instructions" pref auto-reply reads; every save keeps the
 * previous text in History (last 20). The saved text can also be edited by hand (Save / Cancel).
 *
 * Battery: the microphone, speech recognizer and text-to-speech run only while this screen is open;
 * leaving it (onPause) stops them, nothing runs in the background.
 */
public class AiInstructionsActivity extends BaseFragment {

    /** Talk mode stops after this many silent listens in a row (~1 min). */
    private static final int MAX_SILENT = 8;
    /** Talk mode stops after this many recognizer/network errors in a row. */
    private static final int MAX_ERRORS = 3;

    // chat
    private LinearLayout chatBox;
    private ScrollView scroll;
    private EditText typed;
    private TextView status;
    private TextView langButton;
    private TextView voiceButton;
    private final List<InstructionsChat.Turn> turns = new ArrayList<>();
    private boolean busy;
    private boolean voiceMode;
    private boolean lastInputWasVoice;
    private boolean resumed;
    private boolean scrollToChatEnd;

    // draft and saved text
    private LinearLayout draftCard;
    private EditText draftEdit;
    private String draft; // null = no draft
    private EditText savedEdit;
    private LinearLayout savedBar;
    private boolean applyingText;

    private LinearLayout examplesBox;

    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady;
    private TalkLanguages.Lang talkLang;
    private int silentTries;
    private int errorTries;
    private boolean voiceDataOffered;
    private Runnable pendingListen;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ai_instructions_title));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];
        if (fragmentView instanceof ScrollView) {
            scroll = (ScrollView) fragmentView;
        }

        // ---- talk with the AI
        LinearLayout talk = Ui.card(context, content);
        talk.addView(Ui.header(context, context.getString(R.string.conuse_aic_card)));
        talk.addView(Ui.small(context, context.getString(R.string.conuse_aic_info), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        talkLang = TalkLanguages.find(AiSettings.talkLanguage(), Locale.getDefault());
        voiceButton = Ui.button(context, voiceLabel(context), true, () -> setVoiceMode(context, !voiceMode));
        langButton = Ui.button(context, langLabel(context), false, () -> pickLanguage(context));
        talk.addView(Ui.buttonRow(context, voiceButton));
        talk.addView(Ui.buttonRow(context, langButton));
        status = Ui.small(context, "", Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        status.setVisibility(View.GONE);
        talk.addView(status);
        chatBox = new LinearLayout(context);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatBox.setPadding(dp(12), dp(6), dp(12), dp(6));
        talk.addView(chatBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        addBubble(context, false, context.getString(R.string.conuse_aic_start), false);
        scrollToChatEnd = true; // the greeting does not scroll the screen

        typed = Ui.edit(context, context.getString(R.string.conuse_aic_hint), "", true);
        talk.addView(typed, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 17, 0, 17, 0));
        TextView send = Ui.button(context, context.getString(R.string.conuse_aic_send), true, () -> {
            String text = typed.getText().toString().trim();
            if (!text.isEmpty()) {
                typed.setText("");
                lastInputWasVoice = false;
                ownerSays(context, text);
            }
        });
        TextView speak = Ui.button(context, context.getString(R.string.conuse_aic_speak), false, () -> startListening(context));
        talk.addView(Ui.buttonRow(context, send, speak));

        // ---- draft (not saved)
        draftCard = Ui.card(context, content);
        draftCard.addView(Ui.header(context, context.getString(R.string.conuse_aic_draft)));
        draftEdit = Ui.edit(context, "", "", true);
        draftEdit.setMinLines(4);
        draftCard.addView(draftEdit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 17, 0, 17, 6));
        draftEdit.addTextChangedListener(new SimpleWatcher(() -> {
            if (!applyingText && draft != null) {
                draft = draftEdit.getText().toString(); // owner fixes the draft by hand
            }
        }));
        draftCard.addView(Ui.buttonRow(context,
                Ui.button(context, context.getString(R.string.conuse_aic_save), true, () -> saveDraft(context)),
                Ui.button(context, context.getString(R.string.conuse_aic_discard), false, () -> setDraft(null))));
        draftCard.setVisibility(View.GONE);

        // ---- saved instructions (what auto-reply uses), editable by hand
        LinearLayout saved = Ui.card(context, content);
        saved.addView(Ui.header(context, context.getString(R.string.conuse_aic_saved_header)));
        savedEdit = Ui.edit(context, context.getString(R.string.conuse_ai_instructions_hint), AiSettings.instructions(), true);
        savedEdit.setMinLines(6);
        saved.addView(savedEdit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 17, 0, 17, 6));
        savedBar = Ui.buttonRow(context,
                Ui.button(context, context.getString(R.string.conuse_aic_save_changes), true, () -> {
                    AiSettings.saveInstructions(savedEdit.getText().toString());
                    refreshSaved();
                    Toast.makeText(context, R.string.conuse_aic_saved_toast, Toast.LENGTH_SHORT).show();
                }),
                Ui.button(context, context.getString(R.string.conuse_aic_cancel), false, this::refreshSaved));
        savedBar.setVisibility(View.GONE);
        saved.addView(savedBar);
        savedEdit.addTextChangedListener(new SimpleWatcher(() -> {
            if (!applyingText) {
                boolean changed = !savedEdit.getText().toString().equals(AiSettings.instructions());
                savedBar.setVisibility(changed ? View.VISIBLE : View.GONE);
            }
        }));
        saved.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_aic_history), false, () -> showHistory(context))));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_instructions_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_aic_info_hinglish)));

        // ---- examples
        LinearLayout examples = Ui.card(context, content);
        examples.addView(Ui.header(context, context.getString(R.string.conuse_ai_examples)));
        examplesBox = new LinearLayout(context);
        examplesBox.setOrientation(LinearLayout.VERTICAL);
        examples.addView(examplesBox);
        examples.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ai_add_example), false,
                () -> editExample(context, -1))));
        buildExamples(context);
        return fragmentView;
    }

    private String voiceLabel(Context context) {
        return context.getString(voiceMode ? R.string.conuse_aic_talk_stop : R.string.conuse_aic_talk_start);
    }

    private String langLabel(Context context) {
        return context.getString(R.string.conuse_aic_lang, talkLang.nativeName);
    }

    private void pickLanguage(Context context) {
        CharSequence[] items = new CharSequence[TalkLanguages.ALL.length];
        for (int i = 0; i < items.length; i++) {
            TalkLanguages.Lang l = TalkLanguages.ALL[i];
            items[i] = (l == talkLang ? "✓ " : "") + l.label();
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_aic_lang_title));
        b.setItems(items, (d, which) -> {
            talkLang = TalkLanguages.ALL[which];
            AiSettings.setTalkLanguage(talkLang.tag);
            langButton.setText(langLabel(context));
            voiceDataOffered = false;
            if (voiceMode) { // listen again in the new language
                if (recognizer != null) {
                    recognizer.cancel();
                }
                listenSoon(context, 300);
            }
        });
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    /** Talk mode = hands-free: listen → AI answers aloud → listen again, until stopped or a long silence. */
    private void setVoiceMode(Context context, boolean on) {
        voiceMode = on;
        if (voiceButton != null) {
            voiceButton.setText(voiceLabel(context));
        }
        Activity activity = getParentActivity();
        if (activity != null) {
            if (on) {
                activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } else {
                activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        }
        if (on) {
            silentTries = 0;
            errorTries = 0;
            startListening(context);
        } else {
            stopVoice();
        }
    }

    /** Opens the microphone again after {@code delayMs} if talk mode is still on. */
    private void listenSoon(Context context, int delayMs) {
        if (pendingListen != null) {
            AndroidUtilities.cancelRunOnUIThread(pendingListen);
        }
        pendingListen = () -> {
            pendingListen = null;
            if (voiceMode && resumed && !busy) {
                startListening(context);
            }
        };
        AndroidUtilities.runOnUIThread(pendingListen, delayMs);
    }

    // ---- conversation

    private void ownerSays(Context context, String text) {
        if (busy) {
            return;
        }
        if (!AiKeys.hasUsableKey()) {
            if (voiceMode) {
                setVoiceMode(context, false);
            }
            setStatus(context.getString(R.string.conuse_ai_no_key_warning));
            return;
        }
        turns.add(new InstructionsChat.Turn(true, text));
        addBubble(context, true, text, false);
        busy = true;
        setStatus(context.getString(R.string.conuse_aic_thinking));
        InstructionsChat.send(AiSettings.instructions(), draft, new ArrayList<>(turns), talkLang.englishName, r -> {
            busy = false;
            if (getParentActivity() == null || fragmentView == null) {
                return;
            }
            if (!r.ok) {
                setStatus(r.error);
                turns.remove(turns.size() - 1); // let the owner try the same line again
                if (voiceMode) {
                    listenSoon(context, 2500); // keep the talk going: the owner can say it again
                }
                return;
            }
            setStatus("");
            if (!r.say.isEmpty()) {
                turns.add(new InstructionsChat.Turn(false, r.say));
                addBubble(context, false, r.say, false);
            }
            for (String w : r.warnings) {
                addBubble(context, false, context.getString(R.string.conuse_aic_warning, w), true);
            }
            if (!r.draft.isEmpty() && !r.draft.equals(AiSettings.instructions())) {
                setDraft(r.draft);
            }
            if (r.save && draft != null) {
                saveDraft(context); // the owner said yes to saving
            }
            if (voiceMode || lastInputWasVoice) {
                speak(context, r.say);
            }
            if (voiceMode && r.say.isEmpty()) {
                listenSoon(context, 300);
            }
        });
    }

    private void setDraft(String text) {
        draft = text;
        if (draftCard == null) {
            return;
        }
        applyingText = true;
        draftEdit.setText(text == null ? "" : text);
        applyingText = false;
        draftCard.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    private void saveDraft(Context context) {
        if (draft == null) {
            return;
        }
        AiSettings.saveInstructions(draft);
        setDraft(null);
        refreshSaved();
        Toast.makeText(context, R.string.conuse_aic_saved_toast, Toast.LENGTH_SHORT).show();
    }

    private void refreshSaved() {
        if (savedEdit == null) {
            return;
        }
        applyingText = true;
        savedEdit.setText(AiSettings.instructions());
        applyingText = false;
        savedBar.setVisibility(View.GONE);
    }

    private void showHistory(Context context) {
        List<AiSettings.InstructionVersion> list = AiSettings.instructionsHistory();
        if (list.isEmpty()) {
            Toast.makeText(context, R.string.conuse_aic_history_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] items = new CharSequence[list.size()];
        java.text.DateFormat df = DateFormat.getMediumDateFormat(context);
        java.text.DateFormat tf = DateFormat.getTimeFormat(context);
        for (int i = 0; i < list.size(); i++) {
            AiSettings.InstructionVersion v = list.get(i);
            Date d = new Date(v.time);
            String first = v.text.trim().replace('\n', ' ');
            if (first.length() > 60) {
                first = first.substring(0, 60) + "…";
            }
            items[i] = df.format(d) + " " + tf.format(d) + "\n" + first;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_aic_history));
        b.setItems(items, (dlg, which) -> {
            AiSettings.InstructionVersion v = list.get(which);
            AlertDialog.Builder c = new AlertDialog.Builder(context);
            c.setTitle(context.getString(R.string.conuse_aic_history));
            c.setMessage(v.text + "\n\n" + context.getString(R.string.conuse_aic_restore_q));
            c.setPositiveButton(context.getString(R.string.conuse_aic_restore), (d2, w2) -> {
                AiSettings.saveInstructions(v.text); // current text goes into History
                refreshSaved();
                Toast.makeText(context, R.string.conuse_aic_restored, Toast.LENGTH_SHORT).show();
            });
            c.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
            showDialog(c.create());
        });
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private void addBubble(Context context, boolean owner, String text, boolean warning) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextSize(15);
        t.setTextIsSelectable(true);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader);
        int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        if (warning) {
            bg.setColor(0x33FF9800);
        } else if (owner) {
            bg.setColor(Theme.multAlpha(accent, 0.18f));
        } else {
            bg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
        }
        t.setBackground(bg);
        t.setTextColor(textColor);
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                owner ? Gravity.END : Gravity.START, owner ? 48 : 0, 4, owner ? 0 : 48, 4);
        chatBox.addView(t, lp);
        if (scroll != null && scrollToChatEnd) {
            scroll.post(() -> scroll.smoothScrollTo(0, Math.max(0, chatBox.getBottom() + typed.getHeight())));
        }
    }

    private void setStatus(String text) {
        if (status == null) {
            return;
        }
        status.setText(text);
        status.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---- voice

    private void startListening(Context context) {
        if (busy || !resumed) {
            return;
        }
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 23 && activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 3301);
            setStatus(context.getString(R.string.conuse_ai_voice_permission));
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            if (voiceMode) {
                setVoiceMode(context, false);
            }
            setStatus(context.getString(R.string.conuse_ai_voice_unavailable));
            return;
        }
        if (pendingListen != null) {
            AndroidUtilities.cancelRunOnUIThread(pendingListen);
            pendingListen = null;
        }
        if (tts != null) {
            tts.stop(); // don't record the AI's own voice; also lets the owner interrupt it
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) {
                    setStatus(context.getString(R.string.conuse_ai_voice_listening));
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                }

                @Override
                public void onError(int error) {
                    onRecognizerError(context, error);
                }

                @Override
                public void onResults(Bundle results) {
                    ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty() && !list.get(0).trim().isEmpty()) {
                        silentTries = 0;
                        errorTries = 0;
                        lastInputWasVoice = true;
                        ownerSays(context, list.get(0).trim());
                    } else {
                        onRecognizerError(context, SpeechRecognizer.ERROR_NO_MATCH);
                    }
                }

                @Override
                public void onPartialResults(Bundle partial) {
                    ArrayList<String> list = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty() && !list.get(0).isEmpty()) {
                        setStatus("… " + list.get(0));
                    }
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
            });
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, talkLang.tag);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, talkLang.tag);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        // a short thinking pause should not end the sentence
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            setStatus(context.getString(R.string.conuse_ai_voice_unavailable));
        }
    }

    /**
     * What to do when the recognizer ends without words. In talk mode silence and passing errors just open the
     * microphone again (the talk only stops after a long silence or repeated errors); a single Speak tap shows why.
     */
    private void onRecognizerError(Context context, int error) {
        boolean talking = voiceMode && resumed;
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            if (talking) {
                if (++silentTries < MAX_SILENT) {
                    setStatus(context.getString(R.string.conuse_aic_still_listening));
                    listenSoon(context, 250);
                } else {
                    setVoiceMode(context, false);
                    setStatus(context.getString(R.string.conuse_aic_talk_paused));
                }
            } else {
                setStatus(context.getString(R.string.conuse_aic_heard_nothing));
            }
            return;
        }
        if (error == 12 || error == 13) { // ERROR_LANGUAGE_NOT_SUPPORTED / ERROR_LANGUAGE_UNAVAILABLE (Android 12+)
            if (voiceMode) {
                setVoiceMode(context, false);
            }
            setStatus(context.getString(R.string.conuse_aic_lang_unsupported, talkLang.nativeName));
            return;
        }
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            if (voiceMode) {
                setVoiceMode(context, false);
            }
            setStatus(context.getString(R.string.conuse_ai_voice_permission));
            return;
        }
        if (talking && ++errorTries < MAX_ERRORS) {
            // busy/client: the old session is still closing; network/server/audio: often passes
            if (recognizer != null && (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT)) {
                recognizer.cancel();
            }
            setStatus(context.getString(R.string.conuse_aic_retrying, String.valueOf(error)));
            listenSoon(context, error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT ? 600 : 1500);
            return;
        }
        if (voiceMode) {
            setVoiceMode(context, false);
        }
        setStatus(context.getString(R.string.conuse_ai_voice_error, String.valueOf(error)));
    }

    /** Says the AI's answer in the talk language; in talk mode the microphone opens again when it has finished. */
    private void speak(Context context, String text) {
        if (text == null || text.isEmpty() || !resumed) {
            return;
        }
        String voice = TalkLanguages.voiceTag(text, talkLang);
        if (tts == null) {
            tts = new TextToSpeech(context.getApplicationContext(), s -> AndroidUtilities.runOnUIThread(() -> {
                ttsReady = s == TextToSpeech.SUCCESS && tts != null;
                if (!ttsReady) {
                    setStatus(context.getString(R.string.conuse_aic_tts_unavailable));
                    if (voiceMode) {
                        listenSoon(context, 1500);
                    }
                    return;
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String id) {
                        AndroidUtilities.runOnUIThread(() -> setStatus(context.getString(R.string.conuse_aic_speaking)));
                    }

                    @Override
                    public void onDone(String id) {
                        AndroidUtilities.runOnUIThread(() -> {
                            setStatus("");
                            if (voiceMode && resumed) {
                                startListening(context);
                            }
                        });
                    }

                    @Override
                    public void onError(String id) {
                        AndroidUtilities.runOnUIThread(() -> {
                            if (voiceMode && resumed) {
                                listenSoon(context, 400);
                            }
                        });
                    }

                    @Override
                    public void onError(String id, int code) {
                        onError(id);
                    }
                });
                sayNow(context, text, voice);
            }));
        } else if (ttsReady) {
            sayNow(context, text, voice);
        } else {
            setStatus(context.getString(R.string.conuse_aic_tts_unavailable));
            if (voiceMode) {
                listenSoon(context, 1500);
            }
        }
    }

    private void sayNow(Context context, String text, String voiceTag) {
        if (tts == null || !resumed) {
            return;
        }
        int r = tts.setLanguage(Locale.forLanguageTag(voiceTag));
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            offerVoiceData(context, voiceTag);
            if (voiceMode) {
                listenSoon(context, 1500); // the answer is on screen; keep talking
            }
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "conuse_aic");
    }

    /** The phone has no voice for this language: say so, and once per language offer the voice download page. */
    private void offerVoiceData(Context context, String voiceTag) {
        String name = TalkLanguages.find(voiceTag, null).nativeName;
        setStatus(context.getString(R.string.conuse_aic_voice_missing, name));
        if (voiceDataOffered) {
            return;
        }
        voiceDataOffered = true;
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setMessage(context.getString(R.string.conuse_aic_voice_missing_q, name));
        b.setPositiveButton(context.getString(R.string.conuse_aic_voice_download), (d, w) -> {
            Intent i = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
            if (tts != null && tts.getDefaultEngine() != null) {
                i.setPackage(tts.getDefaultEngine());
            }
            try {
                context.startActivity(i);
            } catch (Exception e) {
                Toast.makeText(context, R.string.conuse_aic_tts_unavailable, Toast.LENGTH_LONG).show();
            }
        });
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    /** Microphone and speech off (screen left or voice mode off). */
    private void stopVoice() {
        if (pendingListen != null) {
            AndroidUtilities.cancelRunOnUIThread(pendingListen);
            pendingListen = null;
        }
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Throwable ignore) {
            }
        }
        if (tts != null) {
            tts.stop();
        }
        setStatus("");
    }

    @Override
    public void onResume() {
        super.onResume();
        resumed = true;
    }

    @Override
    public void onPause() {
        super.onPause();
        resumed = false;
        if (voiceMode && getParentActivity() != null) {
            setVoiceMode(getParentActivity(), false); // also clears keep-screen-on
        }
        stopVoice(); // battery: nothing listens or speaks once the screen is left
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        boolean unsavedDraft = draft != null;
        boolean unsavedEdit = savedEdit != null && !savedEdit.getText().toString().equals(AiSettings.instructions());
        if ((unsavedDraft || unsavedEdit) && getParentActivity() != null) {
            if (invoked) {
                Context context = getParentActivity();
                AlertDialog.Builder b = new AlertDialog.Builder(context);
                b.setTitle(context.getString(R.string.conuse_aic_unsaved_title));
                b.setMessage(context.getString(R.string.conuse_aic_unsaved_text));
                b.setPositiveButton(context.getString(R.string.conuse_aic_save), (d, w) -> {
                    if (unsavedDraft) {
                        AiSettings.saveInstructions(draft);
                    } else {
                        AiSettings.saveInstructions(savedEdit.getText().toString());
                    }
                    draft = null;
                    applyingText = true;
                    savedEdit.setText(AiSettings.instructions());
                    applyingText = false;
                    finishFragment();
                });
                b.setNegativeButton(context.getString(R.string.conuse_aic_discard), (d, w) -> {
                    draft = null;
                    applyingText = true;
                    savedEdit.setText(AiSettings.instructions());
                    applyingText = false;
                    finishFragment();
                });
                showDialog(b.create());
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
    }

    // ---- examples (unchanged)

    private void buildExamples(Context context) {
        examplesBox.removeAllViews();
        List<PromptBuilder.Example> list = AiSettings.examples();
        for (int i = 0; i < list.size(); i++) {
            PromptBuilder.Example e = list.get(i);
            final int index = i;
            TextView row = Ui.body(context, "Q: " + e.question + "\nA: " + e.answer);
            row.setBackground(Theme.getSelectorDrawable(true));
            row.setOnClickListener(v -> editExample(context, index));
            examplesBox.addView(row);
        }
    }

    private void editExample(Context context, int index) {
        List<PromptBuilder.Example> list = AiSettings.examples();
        PromptBuilder.Example current = index >= 0 && index < list.size() ? list.get(index) : null;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        EditText q = Ui.edit(context, context.getString(R.string.conuse_ai_example_q), current == null ? "" : current.question, true);
        EditText a = Ui.edit(context, context.getString(R.string.conuse_ai_example_a), current == null ? "" : current.answer, true);
        box.addView(q, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        box.addView(a, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_examples));
        b.setView(box);
        b.setPositiveButton(context.getString(R.string.conuse_ai_save), (d, w) -> {
            List<PromptBuilder.Example> l = AiSettings.examples();
            PromptBuilder.Example e = new PromptBuilder.Example(q.getText().toString().trim(), a.getText().toString().trim());
            if (index >= 0 && index < l.size()) {
                l.set(index, e);
            } else {
                l.add(e);
            }
            AiSettings.setExamples(l);
            buildExamples(context);
        });
        if (current != null) {
            b.setNeutralButton(context.getString(R.string.conuse_ai_delete), (d, w) -> {
                List<PromptBuilder.Example> l = AiSettings.examples();
                if (index < l.size()) {
                    l.remove(index);
                }
                AiSettings.setExamples(l);
                buildExamples(context);
            });
        }
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private static final class SimpleWatcher implements TextWatcher {
        private final Runnable after;

        SimpleWatcher(Runnable after) {
            this.after = after;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            after.run();
        }
    }
}

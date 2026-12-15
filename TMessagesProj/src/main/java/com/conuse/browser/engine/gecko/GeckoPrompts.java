/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine.gecko;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.engine.EngineUi;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.Autocomplete;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.PromptDelegate;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Dialogs for web pages: alert/confirm/prompt, &lt;select&gt;, date/time and colour inputs, file
 * upload, HTTP login, leave-page, re-send form, share, and the "save password?" / "choose login"
 * prompts. GeckoView has no built-in UI for these.
 */
final class GeckoPrompts implements PromptDelegate {

    interface UiSource {
        EngineUi get();
    }

    private final UiSource ui;
    private final boolean incognito;

    GeckoPrompts(UiSource ui, boolean incognito) {
        this.ui = ui;
        this.incognito = incognito;
    }

    private Activity activity() {
        EngineUi u = ui.get();
        return u == null ? null : u.activity();
    }

    /** Completes a result unless a dialog already did (cancel after a button, etc.). */
    static <T> void once(GeckoResult<T> r, T value) {
        try {
            r.complete(value);
        } catch (IllegalStateException ignore) {
        }
    }

    private static <T> GeckoResult<T> result() {
        return new GeckoResult<>();
    }

    private static String titleOr(String title, String fallback) {
        return title == null || title.isEmpty() ? fallback : title;
    }

    @Override
    public GeckoResult<PromptResponse> onAlertPrompt(GeckoSession session, AlertPrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(titleOr(prompt.title, "Message from the page"))
                .setMessage(prompt.message)
                .setPositiveButton("OK", (dialog, w) -> r.complete(prompt.dismiss()))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.dismiss());
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onButtonPrompt(GeckoSession session, ButtonPrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(titleOr(prompt.title, "Confirm"))
                .setMessage(prompt.message)
                .setPositiveButton("OK", (dialog, w) -> r.complete(prompt.confirm(ButtonPrompt.Type.POSITIVE)))
                .setNegativeButton("Cancel", (dialog, w) -> r.complete(prompt.confirm(ButtonPrompt.Type.NEGATIVE)))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.dismiss());
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onTextPrompt(GeckoSession session, TextPrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        EditText edit = edit(a, prompt.defaultValue, InputType.TYPE_CLASS_TEXT);
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(titleOr(prompt.title, "The page asks"))
                .setMessage(prompt.message)
                .setView(wrap(a, edit))
                .setPositiveButton("OK", (dialog, w) -> r.complete(prompt.confirm(edit.getText().toString())))
                .setNegativeButton("Cancel", (dialog, w) -> r.complete(prompt.dismiss()))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.dismiss());
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onAuthPrompt(GeckoSession session, AuthPrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        boolean onlyPassword = (prompt.authOptions.flags & AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText user = edit(a, prompt.authOptions.username, InputType.TYPE_CLASS_TEXT);
        user.setHint("Username");
        EditText pass = edit(a, prompt.authOptions.password, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setHint("Password");
        if (!onlyPassword) {
            box.addView(user);
        }
        box.addView(pass);
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(titleOr(prompt.title, "Sign in"))
                .setMessage(prompt.message)
                .setView(wrap(a, box))
                .setPositiveButton("Sign in", (dialog, w) -> r.complete(onlyPassword
                        ? prompt.confirm(pass.getText().toString())
                        : prompt.confirm(user.getText().toString(), pass.getText().toString())))
                .setNegativeButton("Cancel", (dialog, w) -> r.complete(prompt.dismiss()))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.dismiss());
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onChoicePrompt(GeckoSession session, ChoicePrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        List<ChoicePrompt.Choice> flat = new ArrayList<>();
        flatten(prompt.choices, flat, 0);
        CharSequence[] labels = new CharSequence[flat.size()];
        boolean[] checked = new boolean[flat.size()];
        for (int i = 0; i < flat.size(); i++) {
            ChoicePrompt.Choice c = flat.get(i);
            labels[i] = c.items != null ? "— " + c.label + " —" : c.label;
            checked[i] = c.selected;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle(titleOr(prompt.title, prompt.message));
        if (prompt.type == ChoicePrompt.Type.MULTIPLE) {
            // Telegram's dialog has no multi-choice list: checkable rows in a scroll view
            LinearLayout list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < flat.size(); i++) {
                final int idx = i;
                org.telegram.ui.Cells.CheckBoxCell cell = new org.telegram.ui.Cells.CheckBoxCell(a, 1);
                cell.setText(labels[i], "", checked[i], false);
                cell.setEnabled(!flat.get(i).disabled && flat.get(i).items == null);
                cell.setOnClickListener(v -> {
                    checked[idx] = !checked[idx];
                    cell.setChecked(checked[idx], true);
                });
                list.addView(cell);
            }
            android.widget.ScrollView sv = new android.widget.ScrollView(a);
            sv.addView(list);
            AlertDialog dm = new AlertDialog.Builder(a)
                    .setTitle(titleOr(prompt.title, "Choose"))
                    .setView(sv)
                    .setPositiveButton("OK", (dialog, w) -> {
                        List<ChoicePrompt.Choice> sel = new ArrayList<>();
                        for (int i = 0; i < flat.size(); i++) {
                            if (checked[i] && flat.get(i).items == null) sel.add(flat.get(i));
                        }
                        r.complete(prompt.confirm(sel.toArray(new ChoicePrompt.Choice[0])));
                    })
                    .setNegativeButton("Cancel", (dialog, w) -> r.complete(prompt.dismiss()))
                    .create();
            dm.setOnCancelListener(x -> {
                GeckoPrompts.once(r, prompt.dismiss());
            });
            dm.show();
            return r;
        }
        b.setItems(labels, (dialog, which) -> {
            ChoicePrompt.Choice c = flat.get(which);
            if (c.disabled || c.items != null || c.separator) {
                r.complete(prompt.dismiss());
            } else {
                r.complete(prompt.confirm(c));
            }
        });
        AlertDialog d = b.create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.dismiss());
        });
        d.show();
        return r;
    }

    private static void flatten(ChoicePrompt.Choice[] in, List<ChoicePrompt.Choice> out, int depth) {
        if (in == null) {
            return;
        }
        for (ChoicePrompt.Choice c : in) {
            if (c.separator) {
                continue;
            }
            out.add(c);
            if (c.items != null && depth < 3) {
                flatten(c.items, out, depth + 1);
            }
        }
    }

    @Override
    public GeckoResult<PromptResponse> onColorPrompt(GeckoSession session, ColorPrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        String[] colors = {"#000000", "#ffffff", "#e53935", "#fb8c00", "#fdd835", "#43a047", "#00acc1", "#1e88e5", "#5e35b1", "#d81b60", "#6d4c41", "#757575"};
        CharSequence[] labels = new CharSequence[colors.length + 1];
        for (int i = 0; i < colors.length; i++) {
            android.text.SpannableString s = new android.text.SpannableString("■  " + colors[i]);
            s.setSpan(new android.text.style.ForegroundColorSpan(Color.parseColor(colors[i])), 0, 1, 0);
            labels[i] = s;
        }
        labels[colors.length] = "Type a colour…";
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("Choose colour")
                .setItems(labels, (dialog, which) -> {
                    if (which < colors.length) {
                        r.complete(prompt.confirm(colors[which]));
                        return;
                    }
                    EditText e = edit(a, prompt.defaultValue, InputType.TYPE_CLASS_TEXT);
                    new AlertDialog.Builder(a).setTitle("Colour (#rrggbb)").setView(wrap(a, e))
                            .setPositiveButton("OK", (d2, w2) -> {
                                String v = e.getText().toString().trim();
                                r.complete(v.matches("#[0-9a-fA-F]{6}") ? prompt.confirm(v.toLowerCase(Locale.ROOT)) : prompt.dismiss());
                            })
                            .setNegativeButton("Cancel", (d2, w2) -> r.complete(prompt.dismiss()))
                            .show();
                })
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.dismiss());
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onDateTimePrompt(GeckoSession session, DateTimePrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        Calendar c = Calendar.getInstance();
        String def = prompt.defaultValue == null ? "" : prompt.defaultValue;
        try {
            if (def.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
                c.set(Integer.parseInt(def.substring(0, 4)), Integer.parseInt(def.substring(5, 7)) - 1, Integer.parseInt(def.substring(8, 10)));
            }
            if (prompt.type == DateTimePrompt.Type.TIME && def.matches("\\d{2}:\\d{2}.*")) {
                c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(def.substring(0, 2)));
                c.set(Calendar.MINUTE, Integer.parseInt(def.substring(3, 5)));
            }
        } catch (Exception ignore) {
        }
        int theme = Theme.isCurrentThemeDark() ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        if (prompt.type == DateTimePrompt.Type.TIME) {
            TimePickerDialog t = new TimePickerDialog(a, theme, (v, h, m) ->
                    r.complete(prompt.confirm(String.format(Locale.ROOT, "%02d:%02d", h, m))),
                    c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(a));
            t.setOnCancelListener(x -> r.complete(prompt.dismiss()));
            t.show();
            return r;
        }
        DatePickerDialog dp = new DatePickerDialog(a, theme, (v, y, m, d) -> {
            String date = String.format(Locale.ROOT, "%04d-%02d-%02d", y, m + 1, d);
            if (prompt.type == DateTimePrompt.Type.MONTH) {
                r.complete(prompt.confirm(date.substring(0, 7)));
            } else if (prompt.type == DateTimePrompt.Type.WEEK) {
                Calendar w = Calendar.getInstance();
                w.set(y, m, d);
                r.complete(prompt.confirm(String.format(Locale.ROOT, "%04d-W%02d", w.get(Calendar.YEAR), w.get(Calendar.WEEK_OF_YEAR))));
            } else if (prompt.type == DateTimePrompt.Type.DATETIME_LOCAL) {
                TimePickerDialog t = new TimePickerDialog(a, theme, (v2, h, min) ->
                        r.complete(prompt.confirm(date + String.format(Locale.ROOT, "T%02d:%02d", h, min))),
                        c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(a));
                t.setOnCancelListener(x -> r.complete(prompt.dismiss()));
                t.show();
            } else {
                r.complete(prompt.confirm(date));
            }
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        dp.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.dismiss());
        });
        dp.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onFilePrompt(GeckoSession session, FilePrompt prompt) {
        EngineUi u = ui.get();
        if (u == null) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        u.pickFiles(prompt.mimeTypes, prompt.type == FilePrompt.Type.MULTIPLE, prompt.capture != FilePrompt.Capture.NONE, uris -> {
            if (uris == null || uris.length == 0) {
                r.complete(prompt.dismiss());
            } else if (prompt.type == FilePrompt.Type.MULTIPLE) {
                r.complete(prompt.confirm(u.activity(), uris));
            } else {
                r.complete(prompt.confirm(u.activity(), uris[0]));
            }
        });
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onPopupPrompt(GeckoSession session, PopupPrompt prompt) {
        return GeckoResult.fromValue(prompt.confirm(BrowserStore.blockPopups() ? AllowOrDeny.DENY : AllowOrDeny.ALLOW));
    }

    @Override
    public GeckoResult<PromptResponse> onRedirectPrompt(GeckoSession session, RedirectPrompt prompt) {
        return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW));
    }

    @Override
    public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession session, BeforeUnloadPrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW));
        }
        GeckoResult<PromptResponse> r = result();
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("Leave this page?")
                .setMessage("Changes you made may not be saved.")
                .setPositiveButton("Leave", (dialog, w) -> r.complete(prompt.confirm(AllowOrDeny.ALLOW)))
                .setNegativeButton("Stay", (dialog, w) -> r.complete(prompt.confirm(AllowOrDeny.DENY)))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.confirm(AllowOrDeny.DENY));
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onRepostConfirmPrompt(GeckoSession session, RepostConfirmPrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY));
        }
        GeckoResult<PromptResponse> r = result();
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("Send the form again?")
                .setMessage("This page needs the data you entered before. Sending it again can repeat an action (like a payment).")
                .setPositiveButton("Resend", (dialog, w) -> r.complete(prompt.confirm(AllowOrDeny.ALLOW)))
                .setNegativeButton("Cancel", (dialog, w) -> r.complete(prompt.confirm(AllowOrDeny.DENY)))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, prompt.confirm(AllowOrDeny.DENY));
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onSharePrompt(GeckoSession session, SharePrompt prompt) {
        Activity a = activity();
        if (a == null) {
            return GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.FAILURE));
        }
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain");
        StringBuilder text = new StringBuilder();
        if (prompt.text != null) text.append(prompt.text);
        if (prompt.uri != null) text.append(text.length() > 0 ? "\n" : "").append(prompt.uri);
        send.putExtra(Intent.EXTRA_TEXT, text.toString());
        if (prompt.title != null) send.putExtra(Intent.EXTRA_SUBJECT, prompt.title);
        try {
            a.startActivity(Intent.createChooser(send, "Share"));
            return GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.SUCCESS));
        } catch (Exception e) {
            return GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.FAILURE));
        }
    }

    @Override
    public GeckoResult<PromptResponse> onLoginSave(GeckoSession session, AutocompleteRequest<Autocomplete.LoginSaveOption> request) {
        Activity a = activity();
        if (a == null || incognito || !BrowserStore.savePasswords() || request.options.length == 0) {
            return GeckoResult.fromValue(request.dismiss());
        }
        GeckoResult<PromptResponse> r = result();
        Autocomplete.LoginEntry login = request.options[0].value;
        String who = login.username == null || login.username.isEmpty() ? "" : " for " + login.username;
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("Save password?")
                .setMessage("Conuse can save the password" + who + " on " + com.conuse.browser.core.UrlInput.host(login.origin)
                        + ". It is stored encrypted on this phone only and never goes into backups.")
                .setPositiveButton("Save", (dialog, w) -> r.complete(request.confirm(request.options[0])))
                .setNegativeButton("Not now", (dialog, w) -> r.complete(request.dismiss()))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, request.dismiss());
        });
        d.show();
        return r;
    }

    @Override
    public GeckoResult<PromptResponse> onLoginSelect(GeckoSession session, AutocompleteRequest<Autocomplete.LoginSelectOption> request) {
        Activity a = activity();
        if (a == null || request.options.length == 0) {
            return GeckoResult.fromValue(request.dismiss());
        }
        if (request.options.length == 1) {
            return GeckoResult.fromValue(request.confirm(request.options[0]));
        }
        GeckoResult<PromptResponse> r = result();
        CharSequence[] labels = new CharSequence[request.options.length];
        for (int i = 0; i < labels.length; i++) {
            String u = request.options[i].value.username;
            labels[i] = u == null || u.isEmpty() ? "(no username)" : u;
        }
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("Choose login")
                .setItems(labels, (dialog, which) -> r.complete(request.confirm(request.options[which])))
                .create();
        d.setOnCancelListener(x -> {
            GeckoPrompts.once(r, request.dismiss());
        });
        d.show();
        return r;
    }

    // ---- small view helpers ----

    private static EditText edit(Activity a, String value, int inputType) {
        EditText e = new EditText(a);
        e.setInputType(inputType);
        e.setText(value == null ? "" : value);
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        e.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        return e;
    }

    private static LinearLayout wrap(Activity a, android.view.View v) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(4), dp(22), 0);
        box.addView(v);
        return box;
    }
}

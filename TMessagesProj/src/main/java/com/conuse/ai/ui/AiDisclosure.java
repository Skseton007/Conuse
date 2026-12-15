/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import android.content.Context;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;

import com.conuse.ai.AiConsent;
import com.conuse.ai.provider.AiKey;
import com.conuse.ai.provider.AiKeys;
import com.conuse.ai.provider.ProviderType;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The AI disclosure screen: what is sent, to whom, when, the consent step and how to exclude people.
 * Shown before any AI switch (auto-reply, CRM AI) goes on for the first time; the owner taps
 * "I understand". Telegram API Terms 1.5 / Content Licensing terms.
 */
public final class AiDisclosure {

    private AiDisclosure() {
    }

    public static String text() {
        Set<String> providers = new LinkedHashSet<>();
        boolean freeTraining = false;
        for (AiKey k : AiKeys.list()) {
            providers.add(k.type.title);
            if (k.type == ProviderType.GEMINI) {
                freeTraining = true;
            }
        }
        String who = providers.isEmpty() ? "the AI provider you add (none yet)" : String.join(", ", providers);
        return "What Conuse sends to an AI, and when\n\n"
                + "• Nothing from a chat is sent to an AI until that person answers YES to a short consent message. "
                + "Conuse sends that message itself (no AI) the first time they write while auto-reply is on. "
                + "Until they answer, their chat waits in \"Needs you\" for you.\n"
                + "• After YES: only their new message(s) and the last 3 questions and answers of the past hour go to " + who + ". "
                + "CRM AI (summaries, tags, AI-written reminders) uses at most their last 10 messages. "
                + "Names are never sent; e-mail addresses, phone numbers and card or account numbers are blanked out first.\n"
                + "• NO or \"STOP AI\" from the person turns AI off for that chat. You can also turn AI off for any chat "
                + "(Auto-reply → Chats, or the person's CRM profile) and reset their answer.\n"
                + "• Never for training: Conuse asks OpenAI not to store requests and OpenRouter to use only providers that "
                + "do not collect data. Other providers follow their own API terms"
                + (freeTraining ? "; Google Gemini's FREE tier may use requests to improve Google's models — use a paid Gemini key or another provider for customer chats" : "")
                + ".\n"
                + "• Your own AI Instructions talk (your own words) does not involve any customer chat.\n"
                + "• Keys stay encrypted on this phone; the AI provider is the only place chat text goes.";
    }

    /** Shows the disclosure if it was not accepted yet; runs {@code onAccept} once accepted (now or before). */
    public static void requireThen(BaseFragment fragment, Runnable onAccept, Runnable onCancel) {
        if (AiConsent.disclosureAccepted()) {
            onAccept.run();
            return;
        }
        show(fragment.getParentActivity(), fragment, onAccept, onCancel);
    }

    public static void show(Context context, BaseFragment fragment, Runnable onAccept, Runnable onCancel) {
        if (context == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle("AI and your customers' chats");
        b.setMessage(text());
        b.setPositiveButton("I understand", (d, w) -> {
            AiConsent.acceptDisclosure();
            if (onAccept != null) {
                onAccept.run();
            }
        });
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), (d, w) -> {
            if (onCancel != null) {
                onCancel.run();
            }
        });
        AlertDialog dialog = b.create();
        dialog.setOnCancelListener(d -> {
            if (onCancel != null) {
                onCancel.run();
            }
        });
        if (fragment != null) {
            fragment.showDialog(dialog);
        } else {
            dialog.show();
        }
    }

    /** Edits the consent message customers get. */
    public static void editConsentText(BaseFragment fragment, Runnable done) {
        Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        EditText e = new EditText(context);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setText(AiConsent.text());
        e.setMinLines(4);
        FrameLayout box = new FrameLayout(context);
        box.addView(e, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 20, 8, 20, 0));
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle("Consent message");
        b.setMessage("Sent once, before any AI reply, to each new person. It must say that an AI writes replies and ask for YES or NO.");
        b.setView(box);
        b.setPositiveButton(LocaleController.getString(R.string.Save), (d, w) -> {
            AiConsent.setText(e.getText().toString());
            if (done != null) {
                done.run();
            }
        });
        b.setNeutralButton("Default", (d, w) -> {
            AiConsent.setText("");
            if (done != null) {
                done.run();
            }
        });
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(b.create());
        AndroidUtilities.runOnUIThread(() -> AndroidUtilities.showKeyboard(e), 200);
    }
}

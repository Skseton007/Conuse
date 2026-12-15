/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import com.conuse.ui.Ui;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.conuse.ai.AiConsent;
import com.conuse.ai.AiEngine;
import com.conuse.ai.AiService;
import com.conuse.ai.AiSettings;
import com.conuse.ai.NeedsYou;
import com.conuse.ai.NewUsers;
import com.conuse.ai.provider.AiKey;
import com.conuse.ai.provider.AiKeys;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;

/** Settings → Conuse → Auto-reply and AI: master switch, rules and links to every AI screen. */
public class AiSettingsActivity extends BaseFragment {

    private static final int[] RESUME_OPTIONS = {0, 30, 60, 180, 720, 1440};

    private LinearLayout content;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ai_title));
        View[] root = new View[1];
        content = Ui.scroll(context, root);
        fragmentView = root[0];
        build(context);
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (content != null && getParentActivity() != null) {
            build(getParentActivity());
        }
    }

    private void build(Context context) {
        content.removeAllViews();

        LinearLayout main = Ui.card(context, content);
        boolean on = AiSettings.isMasterOn();
        TextCheckCell master = Ui.check(context, context.getString(R.string.conuse_ai_master),
                context.getString(on ? R.string.conuse_ai_master_on : R.string.conuse_ai_master_off), on, true, value -> {
                    if (!value) {
                        AiEngine.setMaster(context, false);
                        build(context);
                        return;
                    }
                    // first time on: the disclosure screen (what is sent, consent step), then the switch
                    AiDisclosure.requireThen(this, () -> {
                        AiEngine.setMaster(context, true);
                        if (!AiService.isIgnoringBatteryOptimizations(context)) {
                            showBatteryPrompt(context);
                        }
                        build(context);
                    }, () -> build(context));
                });
        master.setDrawCheckRipple(true);
        main.addView(master);
        boolean battery = AiService.isIgnoringBatteryOptimizations(context);
        main.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_battery),
                context.getString(battery ? R.string.conuse_ai_battery_on : R.string.conuse_ai_battery_off),
                R.drawable.msg2_battery, false, () -> AiService.requestIgnoreBatteryOptimizations(context)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_master_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_master_info_hinglish)));
        if (!battery) {
            content.addView(Ui.info(context, context.getString(R.string.conuse_ai_battery_info)));
        }
        if (!AiKeys.hasUsableKey()) {
            TextView warn = Ui.info(context, context.getString(R.string.conuse_ai_no_key_warning));
            warn.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
            content.addView(warn);
        }

        LinearLayout setup = Ui.card(context, content);
        setup.addView(Ui.header(context, context.getString(R.string.conuse_ai_setup_header)));
        setup.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_providers),
                activeProviderSummary(context), R.drawable.msg_bots, true,
                () -> presentFragment(new AiProvidersActivity())));
        setup.addView(Ui.row(context, context.getString(R.string.conuse_ai_instructions), R.drawable.msg_edit, true,
                () -> presentFragment(new AiInstructionsActivity())));
        setup.addView(Ui.row(context, context.getString(R.string.conuse_ai_knowledge), R.drawable.msg_channel, true,
                () -> presentFragment(new AiKnowledgeActivity())));
        setup.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_chats),
                String.valueOf(AiSettings.blockedKeys().size()), R.drawable.msg_block, false,
                () -> presentFragment(new AiChatsActivity())));
        // welcome message lives in the CRM; reachable from here too (where people look for "auto reply")
        setup.addView(Ui.rowValue(context, "Welcome message (CRM)", com.conuse.crm.CrmPrefs.welcomeOn() ? "On" : "Off", R.drawable.msg_edit, false,
                () -> presentFragment(new com.conuse.crm.ui.AutoTextActivity(com.conuse.crm.ui.AutoTextActivity.WELCOME, null))));

        LinearLayout watch = Ui.card(context, content);
        watch.addView(Ui.header(context, context.getString(R.string.conuse_ai_watch_header)));
        watch.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_needs_you),
                String.valueOf(NeedsYou.all().size()), R.drawable.msg_notifications, true,
                () -> presentFragment(new AiWatchActivity(AiWatchActivity.MODE_NEEDS_YOU))));
        watch.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_new_users),
                String.valueOf(NewUsers.today().size()), R.drawable.msg_contacts, false,
                () -> presentFragment(new AiWatchActivity(AiWatchActivity.MODE_NEW_USERS))));

        LinearLayout rules = Ui.card(context, content);
        rules.addView(Ui.header(context, context.getString(R.string.conuse_ai_rules_header)));
        rules.addView(Ui.check(context, context.getString(R.string.conuse_ai_pause), context.getString(R.string.conuse_ai_pause_value),
                AiSettings.pauseWhenOwnerReplies(), true, AiSettings::setPauseWhenOwnerReplies));
        rules.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_resume_after),
                resumeLabel(context, AiSettings.resumeAfterMinutes()), R.drawable.msg_recent, true, () -> pickResume(context)));
        rules.addView(Ui.check(context, context.getString(R.string.conuse_ai_flag_media), context.getString(R.string.conuse_ai_flag_media_value),
                AiSettings.flagMedia(), true, AiSettings::setFlagMedia));
        rules.addView(Ui.check(context, context.getString(R.string.conuse_ai_bot_honesty), context.getString(R.string.conuse_ai_bot_honesty_value),
                AiSettings.botHonesty(), true, AiSettings::setBotHonesty));
        rules.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_bot_line), AiSettings.botLine(), R.drawable.msg_message, true,
                () -> editBotLine(context)));

        LinearLayout privacy = Ui.card(context, content);
        privacy.addView(Ui.header(context, "Privacy and consent"));
        privacy.addView(Ui.row(context, "What is sent to the AI", R.drawable.msg_info, true,
                () -> AiDisclosure.show(context, this, null, null)));
        privacy.addView(Ui.rowValue(context, "Consent message", AiConsent.text(), R.drawable.msg_message, false,
                () -> AiDisclosure.editConsentText(this, () -> build(context))));
        content.addView(Ui.info(context, "Each person gets the consent message once, before any AI reply. Only after their YES is "
                + "their chat sent to the AI. NO or STOP AI turns it off; you can reset it in Chats."));
    }

    private static String activeProviderSummary(Context context) {
        AiKey active = null;
        for (AiKey k : AiKeys.list()) {
            if (!k.enabled) {
                continue;
            }
            if (k.isDefault) {
                active = k;
                break;
            }
            if (active == null) {
                active = k;
            }
        }
        if (active == null) {
            return context.getString(R.string.conuse_ai_payment_none);
        }
        return active.model.isEmpty() ? active.displayName() : active.displayName() + " · " + active.model;
    }

    private static String resumeLabel(Context context, int minutes) {
        if (minutes <= 0) {
            return context.getString(R.string.conuse_ai_resume_never);
        }
        if (minutes < 60) {
            return context.getString(R.string.conuse_ai_resume_minutes, minutes);
        }
        return context.getString(R.string.conuse_ai_resume_hours, minutes / 60);
    }

    private void pickResume(Context context) {
        CharSequence[] items = new CharSequence[RESUME_OPTIONS.length];
        for (int i = 0; i < items.length; i++) {
            items[i] = resumeLabel(context, RESUME_OPTIONS[i]);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_resume_after));
        b.setItems(items, (dialog, which) -> {
            AiSettings.setResumeAfterMinutes(RESUME_OPTIONS[which]);
            build(context);
        });
        showDialog(b.create());
    }

    private void editBotLine(Context context) {
        EditText edit = Ui.edit(context, AiSettings.DEFAULT_BOT_LINE, AiSettings.botLine(), true);
        LinearLayout box = new LinearLayout(context);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        box.addView(edit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_bot_line));
        b.setView(box);
        b.setPositiveButton(context.getString(R.string.conuse_ai_save), (d, w) -> {
            AiSettings.setBotLine(edit.getText().toString());
            build(context);
        });
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private void showBatteryPrompt(Context context) {
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_battery_prompt_title));
        b.setMessage(context.getString(R.string.conuse_ai_battery_prompt));
        b.setPositiveButton(context.getString(R.string.conuse_ai_allow), (d, w) -> AiService.requestIgnoreBatteryOptimizations(context));
        b.setNegativeButton(context.getString(R.string.conuse_ai_later), null);
        showDialog(b.create());
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmAi;
import com.conuse.crm.CrmDb;
import com.conuse.crm.CrmExport;
import com.conuse.crm.CrmPrefs;
import com.conuse.crm.CrmScan;
import com.conuse.crm.CrmSender;
import com.conuse.crm.CrmTestData;
import com.conuse.crm.CrmUi;
import com.conuse.crm.core.ReminderPlan;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

import java.util.List;
import java.util.Set;

/** CRM settings: on/off, accounts, reminders, safety limits, automatic messages, AI, tags, data. */
final class SettingsPage implements CrmActivity.Page {

    private final CrmActivity f;
    private ScrollView scroll;
    private LinearLayout content;

    SettingsPage(CrmActivity f) {
        this.f = f;
    }

    @Override
    public View view() {
        if (scroll == null) {
            Context c = f.getParentActivity();
            scroll = new ScrollView(c);
            content = new LinearLayout(c);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(0, 0, 0, CrmActivity.bottomRoom());
            scroll.addView(content);
        }
        return scroll;
    }

    @Override
    public void refresh() {
        Crm.IO.execute(() -> {
            List<CrmDb.Tag> tags = CrmDb.get().tags(false);
            List<String[]> fields = CrmDb.get().fields(0, 0);
            AndroidUtilities.runOnUIThread(() -> render(tags, fields));
        });
    }

    private void render(List<CrmDb.Tag> tags, List<String[]> fields) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        int y = scroll.getScrollY();
        content.removeAllViews();

        // --- master
        content.addView(CrmStyle.groupHeader(c, "CRM"));
        LinearLayout g = CrmStyle.group(c, content);
        g.addView(CrmStyle.switchRow(c, R.drawable.msg_contacts, CrmStyle.BLUE, "CRM", "Tracks your one-to-one DM chats (never groups or channels). Data stays on this phone.",
                Crm.enabled(), on -> {
                    Crm.enable(on);
                    if (on) {
                        CrmScan.resume();
                    }
                    AndroidUtilities.runOnUIThread(this::refresh, 100);
                }));

        // --- automatic messages
        content.addView(CrmStyle.groupHeader(c, "Automatic messages (welcome / busy reply)"));
        LinearLayout mg = CrmStyle.group(c, content);
        mg.addView(CrmStyle.switchRow(c, R.drawable.msg_add, CrmStyle.GREEN, "Welcome message", "At once, to everybody who writes for the first time or again after 7 days without a message",
                CrmPrefs.welcomeOn(), on -> CrmPrefs.put("welcome_on", on)));
        mg.addView(CrmStyle.hairline(c, 56));
        mg.addView(CrmStyle.row(c, R.drawable.msg_edit, CrmStyle.GREEN, "Edit welcome message", CrmPrefs.welcomeText(), "Edit", () ->
                f.presentFragment(new AutoTextActivity(AutoTextActivity.WELCOME, this::refresh))));
        mg.addView(CrmStyle.hairline(c, 56));
        mg.addView(CrmStyle.row(c, R.drawable.msg_recent, CrmStyle.GREEN, "Who got the welcome", "Sent, waiting, or not sent with the reason", null, () ->
                f.presentFragment(new WelcomeLogActivity())));
        mg.addView(CrmStyle.hairline(c, 56));
        mg.addView(CrmStyle.switchRow(c, R.drawable.msg_mute, CrmStyle.INDIGO, "Busy auto-reply", "“I'll reply shortly” in busy hours, once per person. Never when AI auto-reply answers that chat.",
                CrmPrefs.busyOn(), on -> CrmPrefs.put("busy_on", on)));
        mg.addView(CrmStyle.hairline(c, 56));
        mg.addView(CrmStyle.row(c, R.drawable.msg_calendar2, CrmStyle.INDIGO, "Busy hours", null,
                CrmDialogs.minutesToTime(CrmPrefs.busyStart()) + "–" + CrmDialogs.minutesToTime(CrmPrefs.busyEnd()), () ->
                        CrmDialogs.input(f, "Busy hours", "From–to, may pass midnight, e.g. 21:00-09:00", "21:00-09:00",
                                CrmDialogs.minutesToTime(CrmPrefs.busyStart()) + "-" + CrmDialogs.minutesToTime(CrmPrefs.busyEnd()), false, v -> {
                                    String[] p = v.split("[-–]");
                                    if (p.length == 2) {
                                        int a = CrmDialogs.parseTime(p[0]), b = CrmDialogs.parseTime(p[1]);
                                        if (a >= 0 && b >= 0) {
                                            CrmPrefs.put("busy_start", a);
                                            CrmPrefs.put("busy_end", b);
                                        }
                                    }
                                    refresh();
                                })));
        mg.addView(CrmStyle.hairline(c, 56));
        mg.addView(CrmStyle.row(c, R.drawable.msg_edit, CrmStyle.INDIGO, "Edit busy reply", CrmPrefs.busyText(), "Edit", () ->
                f.presentFragment(new AutoTextActivity(AutoTextActivity.BUSY, this::refresh))));

        // --- accounts
        content.addView(CrmStyle.groupHeader(c, "Accounts the CRM covers"));
        LinearLayout ag = CrmStyle.group(c, content);
        Set<String> ids = CrmPrefs.accounts();
        List<Integer> slots = Crm.loggedInSlots();
        for (int i = 0; i < slots.size(); i++) {
            int a = slots.get(i);
            TLRPC.User me = UserConfig.getInstance(a).getCurrentUser();
            String id = String.valueOf(UserConfig.getInstance(a).getClientUserId());
            String name = me == null ? id : UserObject.getUserName(me);
            String phone = me == null || me.phone == null ? "" : "+" + me.phone;
            if (i > 0) {
                ag.addView(CrmStyle.hairline(c, 16));
            }
            ag.addView(CrmStyle.switchRow(c, 0, 0, name, phone, ids.contains(id), on -> {
                Set<String> s = CrmPrefs.accounts();
                if (on) {
                    s.add(id);
                } else {
                    s.remove(id);
                }
                CrmPrefs.setAccounts(s);
                Crm.invalidateAccounts();
                CrmSender.reschedule();
                CrmScan.resume();
            }));
        }
        content.addView(CrmStyle.footnote(c, "Only ticked accounts are tracked, and reminders go out only from them."));

        // --- reminders
        content.addView(CrmStyle.groupHeader(c, "Automatic reminders"));
        LinearLayout rg = CrmStyle.group(c, content);
        int[] days = CrmPrefs.reminderOffsets();
        rg.addView(CrmStyle.switchRow(c, R.drawable.msg_send, CrmStyle.GREEN, "Send reminders",
                "If someone goes quiet after your message: after " + daysText(days) + ". Then stop.", CrmPrefs.remindersOn(), on -> {
                    if (on) {
                        CrmDialogs.confirm(f, "Turn on reminders?",
                                "Everyone who is not excluded can get a reminder when they go quiet after YOUR message — friends and family too, unless you exclude them "
                                        + "(People → long-press → Actions → Exclude).\n\nOnly chats where you write from now on count; old chats are not reminded "
                                        + "(use “Wake up cold leads” for them). Purchased, blocked, excluded and people who said no never get one.",
                                "Turn on", false, () -> {
                                    CrmPrefs.setRemindersOn(true);
                                    CrmSender.reschedule();
                                    refresh();
                                });
                        AndroidUtilities.runOnUIThread(this::refresh, 300); // switch shows the saved state until confirmed
                    } else {
                        CrmPrefs.setRemindersOn(false);
                        CrmSender.reschedule();
                    }
                }));
        rg.addView(CrmStyle.hairline(c, 56));
        rg.addView(CrmStyle.row(c, R.drawable.msg_calendar2, CrmStyle.ORANGE, "Days after your message", null, ReminderPlan.format(days), () ->
                CrmDialogs.input(f, "Reminder days", "Days after your last message, comma separated, increasing (1–90). Default 2, 7, 15.", "2, 7, 15",
                        ReminderPlan.format(days), false, v -> {
                            CrmPrefs.put("rem_days", ReminderPlan.format(ReminderPlan.parse(v)));
                            CrmSender.reschedule();
                            refresh();
                        })));
        rg.addView(CrmStyle.hairline(c, 56));
        rg.addView(CrmStyle.row(c, R.drawable.msg_bots, CrmStyle.INDIGO, "Reminder text", null, CrmPrefs.useAiText() ? "AI-written" : "My fixed text", () ->
                CrmDialogs.choose(f, "Reminder text", new CharSequence[]{"My fixed text", "AI-written from the conversation (only people who said YES to AI)"}, i -> {
                    if (i != 1) {
                        CrmPrefs.put("rem_mode", "fixed");
                        refresh();
                        return;
                    }
                    com.conuse.ai.ui.AiDisclosure.requireThen(f, () -> {
                        CrmPrefs.put("rem_mode", "ai");
                        CrmAi.prepareReminders();
                        refresh();
                    }, this::refresh);
                })));
        rg.addView(CrmStyle.hairline(c, 56));
        rg.addView(CrmStyle.row(c, R.drawable.msg_edit, CrmStyle.GRAY, "My fixed text", CrmPrefs.reminderText(), null, () ->
                CrmDialogs.input(f, "Fixed reminder text", "{name} = first name. Without it, the greeting line goes on top.", "", CrmPrefs.reminderText(), true, v -> {
                    CrmPrefs.put("rem_text", v.trim().isEmpty() ? CrmPrefs.DEF_REMINDER : v.trim());
                    refresh();
                })));
        rg.addView(CrmStyle.hairline(c, 56));
        rg.addView(CrmStyle.row(c, R.drawable.msg_openprofile, CrmStyle.PINK, "Greeting line", CrmPrefs.greeting(), null, () ->
                CrmDialogs.input(f, "Greeting line", "Put on top of reminders and bulk messages that have no {name}. Example: Namaste {name} ji,", "", CrmPrefs.greeting(), false, v -> {
                    CrmPrefs.put("greeting", v.trim());
                    refresh();
                })));
        content.addView(CrmStyle.footnote(c, "AI texts are written in advance, in one batch, while Conuse is open. At send time nothing calls the AI; if a text is missing, your fixed text is used."));

        // --- safety
        content.addView(CrmStyle.groupHeader(c, "Safety limits"));
        LinearLayout sg = CrmStyle.group(c, content);
        com.conuse.crm.core.Pacing.Rules r = CrmPrefs.rules();
        sg.addView(CrmStyle.row(c, R.drawable.msg_stats, CrmStyle.RED, "Messages per day", "Reminders + bulk together", String.valueOf(r.dailyLimit), () ->
                CrmDialogs.number(f, "Messages per day", "Reminders and bulk messages together. Default 40.", r.dailyLimit, 1, 300, v -> {
                    CrmPrefs.put("daily_limit", v);
                    CrmSender.reschedule();
                    refresh();
                })));
        sg.addView(CrmStyle.hairline(c, 56));
        int gapMin = CrmPrefs.p().getInt("gap_min", 3);
        sg.addView(CrmStyle.row(c, R.drawable.msg_retry, CrmStyle.ORANGE, "Gap between messages", null, gapMin + " min", () ->
                CrmDialogs.number(f, "Minutes between messages", "A small random extra wait is added. Default 3.", gapMin, 1, 120, v -> {
                    CrmPrefs.put("gap_min", v);
                    CrmSender.reschedule();
                    refresh();
                })));
        sg.addView(CrmStyle.hairline(c, 56));
        sg.addView(CrmStyle.row(c, R.drawable.msg_calendar2, CrmStyle.BLUE, "Sending hours", null,
                CrmDialogs.minutesToTime(r.windowStartMin) + "–" + CrmDialogs.minutesToTime(r.windowEndMin), () ->
                        CrmDialogs.input(f, "Sending hours", "From–to, e.g. 09:00-21:00", "09:00-21:00",
                                CrmDialogs.minutesToTime(r.windowStartMin) + "-" + CrmDialogs.minutesToTime(r.windowEndMin), false, v -> {
                                    String[] p = v.split("[-–]");
                                    if (p.length == 2) {
                                        int a = CrmDialogs.parseTime(p[0]), b = CrmDialogs.parseTime(p[1]);
                                        if (a >= 0 && b > a) {
                                            CrmPrefs.put("win_start", a);
                                            CrmPrefs.put("win_end", b);
                                            CrmSender.reschedule();
                                        }
                                    }
                                    refresh();
                                })));
        String paused = CrmPrefs.pausedReason();
        sg.addView(CrmStyle.hairline(c, 56));
        sg.addView(CrmStyle.row(c, R.drawable.msg_block, paused.isEmpty() ? CrmStyle.GREEN : CrmStyle.RED, paused.isEmpty() ? "Sending is running" : "Stopped by Telegram",
                paused.isEmpty() ? "If Telegram says “slow down”, sending stops by itself and shows here." : paused, paused.isEmpty() ? null : "Resume",
                paused.isEmpty() ? null : () -> {
                    CrmSender.resume();
                    refresh();
                }));
        sg.addView(CrmStyle.hairline(c, 56));
        boolean exact = CrmSender.canExact(c);
        sg.addView(CrmStyle.row(c, R.drawable.msg_calendar2, exact ? CrmStyle.GREEN : CrmStyle.ORANGE, "Alarms & reminders permission",
                exact ? "Allowed — sends wake the phone on time, then it sleeps again" : "Needed once so reminders are on time", exact ? "On" : "Allow",
                () -> TodayPage.openExactAlarmSetting(c)));

        // --- AI + extras
        content.addView(CrmStyle.groupHeader(c, "AI and extras"));
        LinearLayout xg = CrmStyle.group(c, content);
        xg.addView(CrmStyle.switchRow(c, R.drawable.msg_bots, CrmStyle.INDIGO, "AI tagging", "AI suggests and applies tags (New, Interested…) while Conuse is open",
                CrmPrefs.aiTagging(), on -> aiSwitch("ai_tags", on)));
        xg.addView(CrmStyle.hairline(c, 56));
        xg.addView(CrmStyle.switchRow(c, R.drawable.msg_discussion, CrmStyle.TEAL, "Conversation summary", "2–3 lines on each person's card: what they asked, where it stopped",
                CrmPrefs.aiSummary(), on -> aiSwitch("ai_summary", on)));
        xg.addView(CrmStyle.hairline(c, 56));
        xg.addView(CrmStyle.switchRow(c, R.drawable.msg_payment_card, CrmStyle.GREEN, "Earnings", "Sales today / week / month and best course. Private to you.",
                CrmPrefs.earningsOn(), on -> CrmPrefs.put("earnings_on", on)));
        content.addView(CrmStyle.footnote(c, "AI uses the keys from Settings → Conuse → Auto-reply and AI, and only for people who answered YES to the AI consent message "
                + "(Telegram's rules). Everyone else gets your fixed text. Promise and complaint checks also work without AI, on the phone."));

        // --- tags
        content.addView(CrmStyle.groupHeader(c, "Tags"));
        LinearLayout tg = CrmStyle.group(c, content);
        for (CrmDb.Tag t : tags) {
            tg.addView(CrmStyle.row(c, 0, 0, t.name, t.builtin ? "Built-in" : null, null, t.builtin ? null : () ->
                    CrmDialogs.confirm(f, "Delete tag “" + t.name + "”?", "It is removed from everyone who has it.", "Delete", true, () -> Crm.IO.execute(() -> {
                        CrmDb.get().deleteTag(t.id);
                        CrmUi.changed();
                    }))));
            tg.addView(CrmStyle.hairline(c, 16));
        }
        tg.addView(CrmStyle.row(c, R.drawable.msg_add, CrmStyle.BLUE, "New tag", null, null, () ->
                CrmDialogs.input(f, "New tag", null, "e.g. Webinar 2027", "", false, v -> {
                    if (!v.trim().isEmpty()) {
                        int[] colors = {CrmStyle.TEAL, CrmStyle.PINK, CrmStyle.INDIGO, CrmStyle.ORANGE, CrmStyle.GREEN, CrmStyle.BLUE};
                        Crm.IO.execute(() -> {
                            CrmDb.get().addTag(v.trim(), colors[(int) (Math.random() * colors.length)]);
                            CrmUi.changed();
                        });
                    }
                })));

        // --- custom fields
        content.addView(CrmStyle.groupHeader(c, "Profile fields"));
        LinearLayout fg = CrmStyle.group(c, content);
        for (String[] fd : fields) {
            fg.addView(CrmStyle.row(c, 0, 0, fd[1], null, null, () ->
                    CrmDialogs.confirm(f, "Delete field “" + fd[1] + "”?", "Its values are removed from every profile.", "Delete", true, () -> Crm.IO.execute(() -> {
                        CrmDb.get().deleteField(Long.parseLong(fd[0]));
                        CrmUi.changed();
                    }))));
            fg.addView(CrmStyle.hairline(c, 16));
        }
        fg.addView(CrmStyle.row(c, R.drawable.msg_add, CrmStyle.BLUE, "New field", "e.g. City, Budget, Course wanted", null, () ->
                CrmDialogs.input(f, "New profile field", null, "Field name", "", false, v -> {
                    if (!v.trim().isEmpty()) {
                        Crm.IO.execute(() -> {
                            CrmDb.get().addField(v.trim());
                            CrmUi.changed();
                        });
                    }
                })));

        // --- data
        content.addView(CrmStyle.groupHeader(c, "Data"));
        LinearLayout dg = CrmStyle.group(c, content);
        dg.addView(CrmStyle.row(c, R.drawable.msg_share, CrmStyle.GREEN, "Export to Excel (CSV)", "Name, tags, note, purchases, last message", null, () -> CrmExport.export(f)));
        dg.addView(CrmStyle.hairline(c, 56));
        dg.addView(CrmStyle.row(c, R.drawable.msg_block, CrmStyle.GRAY, "Excluded from reminders", null, null, () -> f.showPeople(CrmDb.L_EXCLUDED)));
        dg.addView(CrmStyle.hairline(c, 56));
        dg.addView(CrmStyle.row(c, R.drawable.msg_filled_blocked, CrmStyle.RED, "Block list", null, null, () -> f.showPeople(CrmDb.L_BLOCKED)));
        dg.addView(CrmStyle.hairline(c, 56));
        dg.addView(CrmStyle.row(c, R.drawable.msg_download, CrmStyle.BLUE, "Backup", "CRM data is in Settings → Conuse → Backup", null,
                () -> f.presentFragment(new com.conuse.backup.BackupActivity())));
        content.addView(CrmStyle.footnote(c, "All CRM data is in its own file on this phone. “Clear cache” does not touch it."));

        if (BuildVars.DEBUG_VERSION) {
            content.addView(CrmStyle.groupHeader(c, "Test tools (test build only)"));
            LinearLayout tt = CrmStyle.group(c, content);
            tt.addView(CrmStyle.switchRow(c, 0, 0, "Fast test: minutes instead of days", "Reminder days become minutes, gap ≤ 20 s", CrmPrefs.testFast(), on -> {
                CrmPrefs.put("test_fast", on);
                CrmSender.reschedule();
            }));
            tt.addView(CrmStyle.hairline(c, 16));
            tt.addView(CrmStyle.switchRow(c, 0, 0, "Simulate a flood wait on the next send", "Nothing is sent; sending must stop and show it",
                    CrmPrefs.p().getBoolean("test_flood", false), on -> CrmPrefs.put("test_flood", on)));
            tt.addView(CrmStyle.hairline(c, 16));
            tt.addView(CrmStyle.row(c, 0, 0, "Add 5,000 fake customers", "Not real chats; nothing is ever sent to them", null, () -> CrmTestData.addFakes(5000)));
            tt.addView(CrmStyle.hairline(c, 16));
            tt.addView(CrmStyle.row(c, 0, 0, "Sender test: 4 reminders due now, 1 failing", "Fake customers, dry run: nothing reaches Telegram (logcat tag ConuseCrm)",
                    null, CrmTestData::addDueTest));
            tt.addView(CrmStyle.hairline(c, 16));
            tt.addView(CrmStyle.row(c, 0, 0, "Remove fake customers", null, null, CrmTestData::removeFakes));
            tt.addView(CrmStyle.hairline(c, 16));
            tt.addView(CrmStyle.row(c, 0, 0, "Scan again from scratch", null, null, () -> {
                for (int a : Crm.trackedSlots()) {
                    CrmScan.reset(a);
                }
                AndroidUtilities.runOnUIThread(CrmScan::resume, 500);
            }));
        }
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private static String daysText(int[] d) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < d.length; i++) {
            if (i > 0) {
                b.append(i == d.length - 1 ? ", then " : ", ");
            }
            b.append(d[i] == 7 ? "1 week" : d[i] + (d[i] == 1 ? " day" : " days"));
        }
        return b.toString();
    }

    /** An AI switch: turning it on needs the AI disclosure accepted first (Telegram's consent rules). */
    private void aiSwitch(String key, boolean on) {
        if (!on) {
            CrmPrefs.put(key, false);
            return;
        }
        com.conuse.ai.ui.AiDisclosure.requireThen(f, () -> CrmPrefs.put(key, true), this::refresh);
    }
}

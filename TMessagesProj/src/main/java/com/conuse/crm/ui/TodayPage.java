/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmData;
import com.conuse.crm.CrmDb;
import com.conuse.crm.CrmPrefs;
import com.conuse.crm.CrmScan;
import com.conuse.crm.CrmSender;
import com.conuse.crm.core.CrmTime;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.Components.LayoutHelper;

import java.util.List;
import java.util.Locale;

/** Today: alerts, the daily report card, the numbers, who is waiting, promises, earnings. */
final class TodayPage implements CrmActivity.Page {

    private final CrmActivity f;
    private ScrollView scroll;
    private LinearLayout content;
    private boolean loading;

    TodayPage(CrmActivity f) {
        this.f = f;
    }

    @Override
    public View view() {
        if (scroll == null) {
            Context c = f.getParentActivity();
            scroll = new ScrollView(c);
            scroll.setFillViewport(true);
            content = new LinearLayout(c);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(0, 0, 0, CrmActivity.bottomRoom());
            scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        }
        return scroll;
    }

    private static final class Data {
        CrmData.Stats s;
        JSONObject card;
        List<CrmDb.Promise> promises;
        List<CrmDb.Person> complaints;
        List<CrmDb.Failure> failures;
        java.util.Map<String, String> names = new java.util.HashMap<>();
    }

    @Override
    public void refresh() {
        if (loading || f.getParentActivity() == null) {
            return;
        }
        loading = true;
        Crm.IO.execute(() -> {
            Data d = new Data();
            try {
                d.s = CrmData.stats();
                d.card = CrmData.todayCard();
                d.promises = CrmDb.get().promisesDue(CrmTime.dayKey(System.currentTimeMillis()));
                for (CrmDb.Promise p : d.promises) {
                    CrmDb.Person q = CrmDb.get().person(p.acc, p.uid);
                    d.names.put(p.acc + ":" + p.uid, q == null ? String.valueOf(p.uid) : q.name);
                }
                CrmDb.Filter fl = new CrmDb.Filter();
                fl.list = CrmDb.L_COMPLAINTS;
                fl.accounts = Crm.trackedSlots();
                d.complaints = CrmDb.get().page(fl, 0, System.currentTimeMillis());
                long seen = Math.max(CrmPrefs.p().getLong("fail_seen", 0), System.currentTimeMillis() - 7 * CrmTime.DAY);
                d.failures = CrmDb.get().failuresSince(seen, 5);
            } catch (Throwable e) {
                org.telegram.messenger.FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                loading = false;
                if (d.s != null) {
                    render(d);
                }
            });
        });
    }

    private void render(Data d) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        int y = scroll.getScrollY();
        content.removeAllViews();
        CrmData.Stats s = d.s;

        // --- alerts on top
        if (!Crm.enabled()) {
            LinearLayout g = alert(c, "CRM is off", "Turn it on in Settings to start tracking your DM chats.", CrmStyle.GRAY);
            g.addView(pad(CrmStyle.softButton(c, "Open Settings", 0, () -> f.select(CrmActivity.TAB_SETTINGS))));
        }
        String paused = CrmPrefs.pausedReason();
        if (!paused.isEmpty()) {
            long until = CrmPrefs.pausedUntil();
            String when = until > 0 ? android.text.format.DateFormat.format("HH:mm", until).toString() : "";
            LinearLayout g = alert(c, "Sending stopped by Telegram",
                    "Telegram answered “" + paused + "”. All reminders and bulk messages are on hold. "
                            + (until > 0 ? "Sending resumes by itself at " + when + "." : "Wait a while, then resume."), CrmStyle.RED);
            g.addView(pad(CrmStyle.softButton(c, "Resume sending", CrmStyle.RED, () -> {
                CrmSender.resume();
                refresh();
            })));
        }
        List<CrmDb.Failure> failed = d.failures;
        if (failed != null && !failed.isEmpty()) {
            StringBuilder b = new StringBuilder();
            for (CrmDb.Failure fl : failed) {
                if (b.length() > 0) {
                    b.append('\n');
                }
                b.append("• ").append(fl.name.isEmpty() ? "Someone" : fl.name).append(" (")
                        .append(fl.kind == CrmDb.K_BULK ? "bulk" : "reminder").append("): ").append(fl.err);
            }
            LinearLayout g = alert(c, "Messages not sent", b.toString(), CrmStyle.ORANGE);
            g.addView(pad(CrmStyle.softButton(c, "OK, hide", CrmStyle.ORANGE, () -> {
                CrmPrefs.put("fail_seen", System.currentTimeMillis());
                refresh();
            })));
        }
        if (Crm.enabled() && (CrmPrefs.remindersOn() || hasQueued(s)) && !CrmSender.canExact(c)) {
            LinearLayout g = alert(c, "Allow “Alarms & reminders”",
                    "So reminders go out on time even when the phone sleeps, Android needs this one-time permission. Without it they can be late.", CrmStyle.ORANGE);
            g.addView(pad(CrmStyle.softButton(c, "Open the setting", CrmStyle.ORANGE, () -> openExactAlarmSetting(c))));
        }
        String scan = CrmScan.progress();
        if (Crm.enabled() && !scan.isEmpty()) {
            alert(c, CrmScan.isRunning() ? "Scanning your chats" : "First scan", scan + "\nRuns only while Conuse is open. Nothing runs in the background.", CrmStyle.BLUE);
        }

        // --- complaints first, red
        if (d.complaints != null && !d.complaints.isEmpty()) {
            content.addView(CrmStyle.groupHeader(c, "Complaints"));
            LinearLayout g = CrmStyle.group(c, content);
            for (int i = 0; i < Math.min(5, d.complaints.size()); i++) {
                CrmDb.Person p = d.complaints.get(i);
                if (i > 0) {
                    g.addView(CrmStyle.hairline(c, 56));
                }
                g.addView(CrmStyle.row(c, R.drawable.msg_report, CrmStyle.RED, p.name, p.lastText, ago(p.lastIn),
                        () -> f.openProfile(p.acc, p.uid)));
            }
        }

        // --- daily report card
        content.addView(CrmStyle.groupHeader(c, "Today's card · " + android.text.format.DateFormat.format("EEE d MMM", System.currentTimeMillis())));
        LinearLayout card = CrmStyle.group(c, content);
        JSONArray follow = d.card == null ? new JSONArray() : d.card.optJSONArray("follow");
        int followN = follow == null ? 0 : follow.length();
        card.addView(CrmStyle.row(c, R.drawable.msg_calendar2, CrmStyle.ORANGE, "Follow up today", null, String.valueOf(followN),
                followN > 0 ? () -> f.showPeople(CrmDb.L_FOLLOW_TODAY) : null));
        if (follow != null) {
            for (int i = 0; i < Math.min(6, follow.length()); i++) {
                JSONObject o = follow.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                int acc = o.optInt("acc");
                long uid = o.optLong("uid");
                card.addView(CrmStyle.hairline(c, 56));
                card.addView(CrmStyle.row(c, 0, 0, "   • " + o.optString("name"), null, null, () -> f.openProfile(acc, uid)));
            }
        }
        card.addView(CrmStyle.hairline(c, 56));
        card.addView(CrmStyle.row(c, R.drawable.msg_add, CrmStyle.GREEN, "New leads today", null, String.valueOf(d.card == null ? 0 : d.card.optLong("new")),
                null));
        card.addView(CrmStyle.hairline(c, 56));
        card.addView(CrmStyle.row(c, R.drawable.msg_discussion, CrmStyle.BLUE, "Replies pending", null, String.valueOf(d.card == null ? 0 : d.card.optLong("pending")),
                () -> f.showPeople(CrmDb.L_PENDING)));
        content.addView(CrmStyle.footnote(c, "A new card appears every day; yesterday's is removed by itself."));

        // --- numbers
        content.addView(CrmStyle.groupHeader(c, "Now"));
        CrmStyle.tileRow(c, content, CrmStyle.tile(c, String.valueOf(s.messagedToday), "messaged today", CrmStyle.BLUE, null),
                CrmStyle.tile(c, String.valueOf(s.newToday), "new today", CrmStyle.GREEN, null));
        CrmStyle.tileRow(c, content, CrmStyle.tile(c, String.valueOf(s.replyPending), "need your reply", CrmStyle.ORANGE, () -> f.showPeople(CrmDb.L_PENDING)),
                CrmStyle.tile(c, String.valueOf(s.purchases), "purchases", CrmStyle.PURPLE, () -> f.showPeople(CrmDb.L_PURCHASED)));
        CrmStyle.tileRow(c, content, CrmStyle.tile(c, String.valueOf(s.payPending), "payment pending", CrmStyle.TEAL, () -> f.showPeople(CrmDb.L_PAYPENDING)),
                CrmStyle.tile(c, String.valueOf(s.total), "people in CRM", CrmStyle.INDIGO, () -> f.showPeople(CrmDb.L_ALL)));

        // --- waiting
        if (!s.waitingPeople.isEmpty()) {
            content.addView(CrmStyle.groupHeader(c, "Waiting for you · " + s.waiting));
            LinearLayout g = CrmStyle.group(c, content);
            for (int i = 0; i < s.waitingPeople.size(); i++) {
                CrmDb.Person p = s.waitingPeople.get(i);
                if (i > 0) {
                    g.addView(CrmStyle.hairline(c, 14));
                }
                g.addView(CrmStyle.row(c, 0, 0, p.name, p.lastText, waited(p.lastIn), () -> f.openProfile(p.acc, p.uid)));
            }
            g.addView(CrmStyle.hairline(c, 14));
            g.addView(CrmStyle.row(c, 0, 0, "See everyone waiting", null, null, () -> f.showPeople(CrmDb.L_WAITING)));
        }

        // --- promises
        if (d.promises != null && !d.promises.isEmpty()) {
            content.addView(CrmStyle.groupHeader(c, "Promises due"));
            LinearLayout g = CrmStyle.group(c, content);
            for (int i = 0; i < Math.min(8, d.promises.size()); i++) {
                CrmDb.Promise p = d.promises.get(i);
                if (i > 0) {
                    g.addView(CrmStyle.hairline(c, 14));
                }
                String who = (p.mine ? "You promised " : "") + d.names.get(p.acc + ":" + p.uid);
                LinearLayout r = CrmStyle.row(c, 0, 0, who, "“" + p.text + "”", p.day < CrmTime.dayKey(System.currentTimeMillis()) ? "late" : "today",
                        () -> f.openProfile(p.acc, p.uid));
                TextView done = CrmStyle.softButton(c, "Done", CrmStyle.GREEN, () -> Crm.IO.execute(() -> {
                    CrmDb.get().promiseDone(p.id);
                    com.conuse.crm.CrmUi.changed();
                }));
                r.addView(done, LayoutHelper.createLinear(-2, 36, 8, 0, 0, 0));
                g.addView(r);
            }
        }

        // --- reminders
        content.addView(CrmStyle.groupHeader(c, "Reminders"));
        LinearLayout rg = CrmStyle.group(c, content);
        rg.addView(CrmStyle.row(c, R.drawable.msg_send, CrmStyle.BLUE, "Sent", null, String.valueOf(s.remindersSent), null));
        rg.addView(CrmStyle.hairline(c, 56));
        rg.addView(CrmStyle.row(c, R.drawable.msg_discussion, CrmStyle.GREEN, "Got a reply", null,
                s.remindersReplied + pct(s.remindersReplied, s.remindersSent), null));
        rg.addView(CrmStyle.hairline(c, 56));
        rg.addView(CrmStyle.row(c, R.drawable.msg_edit, CrmStyle.GRAY, "Your fixed text", null,
                s.fixedReplied + " / " + s.fixedSent + pct(s.fixedReplied, s.fixedSent), null));
        rg.addView(CrmStyle.hairline(c, 56));
        rg.addView(CrmStyle.row(c, R.drawable.msg_bots, CrmStyle.INDIGO, "AI-written", null,
                s.aiReplied + " / " + s.aiSent + pct(s.aiReplied, s.aiSent), null));
        String next = CrmSender.describeNext();
        if (!next.isEmpty() && paused.isEmpty()) {
            rg.addView(CrmStyle.hairline(c, 56));
            rg.addView(CrmStyle.row(c, R.drawable.msg_calendar2, CrmStyle.ORANGE, "Next send", null, next, null));
        }

        // --- tags
        content.addView(CrmStyle.groupHeader(c, "Tags"));
        LinearLayout tg = CrmStyle.group(c, content);
        for (int i = 0; i < s.tags.size(); i++) {
            CrmDb.Tag t = s.tags.get(i);
            if (i > 0) {
                tg.addView(CrmStyle.hairline(c, 14));
            }
            LinearLayout r = CrmStyle.row(c, 0, 0, "", null, String.valueOf(t.count), () -> {
                f.showPeopleTag(t.id);
            });
            ((LinearLayout) r.getChildAt(0)).removeAllViews();
            ((LinearLayout) r.getChildAt(0)).addView(CrmStyle.badge(c, t.name, t.color == 0 ? CrmStyle.BLUE : t.color), LayoutHelper.createLinear(-2, -2));
            tg.addView(r);
        }

        // --- growth
        content.addView(CrmStyle.groupHeader(c, "Growth"));
        CrmStyle.tileRow(c, content, CrmStyle.tile(c, String.valueOf(s.newWeek), "new this week", CrmStyle.GREEN, null),
                CrmStyle.tile(c, String.valueOf(s.newMonth), "new this month", CrmStyle.GREEN, null));
        CrmStyle.tileRow(c, content, CrmStyle.tile(c, String.valueOf(s.buyWeek), "purchases this week", CrmStyle.PURPLE, null),
                CrmStyle.tile(c, String.valueOf(s.buyMonth), "purchases this month", CrmStyle.PURPLE, null));

        // --- earnings (private, can be off)
        if (CrmPrefs.earningsOn()) {
            content.addView(CrmStyle.groupHeader(c, "Earnings (only you see this)"));
            CrmStyle.tileRow(c, content, CrmStyle.tile(c, CrmData.money(s.salesToday), "today", CrmStyle.GREEN, null),
                    CrmStyle.tile(c, CrmData.money(s.salesWeek), "this week", CrmStyle.GREEN, null));
            CrmStyle.tileRow(c, content, CrmStyle.tile(c, CrmData.money(s.salesMonth), "this month", CrmStyle.GREEN, null),
                    CrmStyle.tile(c, s.topCourse.isEmpty() ? "—" : s.topCourse, s.topCourse.isEmpty() ? "best course" : "best course · " + s.topCourseCount + " sold",
                            CrmStyle.PURPLE, null));
        }

        // --- referrals
        if (!s.referrers.isEmpty()) {
            content.addView(CrmStyle.groupHeader(c, "Who brings new people"));
            LinearLayout g = CrmStyle.group(c, content);
            for (int i = 0; i < s.referrers.size(); i++) {
                if (i > 0) {
                    g.addView(CrmStyle.hairline(c, 14));
                }
                g.addView(CrmStyle.row(c, 0, 0, s.referrers.get(i)[0], null, s.referrers.get(i)[1] + " referred", null));
            }
        }
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private static boolean hasQueued(CrmData.Stats s) {
        return !CrmSender.describeNext().isEmpty();
    }

    private LinearLayout alert(Context c, String title, String text, int color) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setPadding(dp(16), dp(14), dp(16), dp(12));
        g.setBackground(CrmStyle.round(androidx.core.graphics.ColorUtils.setAlphaComponent(color, CrmStyle.dark() ? 50 : 26), 14));
        g.addView(CrmStyle.label(c, title, 16, color, true));
        TextView t = CrmStyle.label(c, text, 14, CrmStyle.text(), false);
        t.setLineSpacing(0, 1.12f);
        g.addView(t, LayoutHelper.createLinear(-1, -2, 0, 4, 0, 0));
        content.addView(g, LayoutHelper.createLinear(-1, -2, 16, 12, 16, 0));
        return g;
    }

    private static View pad(View v) {
        LinearLayout l = new LinearLayout(v.getContext());
        l.addView(v, LayoutHelper.createLinear(-2, -2, 0, 10, 0, 0));
        return l;
    }

    static void openExactAlarmSetting(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + c.getPackageName()));
                c.startActivity(i);
            }
        } catch (Throwable e) {
            try {
                c.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.getPackageName())));
            } catch (Throwable ignore) {
            }
        }
    }

    static String pct(long a, long b) {
        return b <= 0 ? "" : String.format(Locale.US, " (%d%%)", Math.round(100.0 * a / b));
    }

    static String ago(long ts) {
        if (ts <= 0) {
            return "";
        }
        long d = CrmTime.daysBetween(ts, System.currentTimeMillis(), null);
        if (d <= 0) {
            return android.text.format.DateFormat.format("HH:mm", ts).toString();
        }
        if (d == 1) {
            return "yesterday";
        }
        if (d < 7) {
            return d + " days";
        }
        return android.text.format.DateFormat.format("d MMM", ts).toString();
    }

    static String waited(long ts) {
        if (ts <= 0) {
            return "";
        }
        long d = CrmTime.daysBetween(ts, System.currentTimeMillis(), null);
        if (d <= 0) {
            long h = Math.max(0, (System.currentTimeMillis() - ts) / CrmTime.HOUR);
            return h + " h";
        }
        return d + (d == 1 ? " day" : " days");
    }
}

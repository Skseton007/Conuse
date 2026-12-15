/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmAi;
import com.conuse.crm.CrmData;
import com.conuse.crm.CrmDb;
import com.conuse.crm.CrmPrefs;
import com.conuse.crm.CrmUi;
import com.conuse.crm.core.CrmTime;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One person in one place: summary, tags, status (purchased, payment pending, reminders, block),
 * follow-up marker, note, courses, referral, custom fields, reminder history, purchases.
 */
public class CrmProfileActivity extends BaseFragment implements CrmUi.Listener {

    private final int acc;
    private final long uid;
    private ScrollView scroll;
    private LinearLayout content;

    public CrmProfileActivity(int account, long uid) {
        this.acc = account;
        this.uid = uid;
    }

    /** From a chat's ⋮ menu: makes sure the person exists in the CRM first. */
    public static void openFromChat(BaseFragment from, int account, long uid) {
        TLRPC.User u = MessagesController.getInstance(account).getUser(uid);
        if (u == null || u.bot || uid <= 0) {
            return;
        }
        String name = UserObject.getUserName(u);
        String first = u.first_name == null ? "" : u.first_name;
        String uname = UserObject.getPublicUsername(u) == null ? "" : UserObject.getPublicUsername(u);
        Crm.IO.execute(() -> {
            CrmDb.get().ensure(account, uid, name, first, uname);
            AndroidUtilities.runOnUIThread(() -> from.presentFragment(new CrmProfileActivity(account, uid)));
        });
    }

    @Override
    public View createView(Context c) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setBackgroundColor(CrmStyle.bg());
        actionBar.setItemsColor(CrmStyle.text(), false);
        actionBar.setTitleColor(CrmStyle.text());
        actionBar.setCastShadows(false);
        actionBar.setTitle("Customer");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        scroll = new ScrollView(c);
        scroll.setBackgroundColor(CrmStyle.bg());
        content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(40));
        scroll.addView(content);
        fragmentView = scroll;
        load();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        CrmUi.add(this);
        load();
    }

    @Override
    public void onPause() {
        super.onPause();
        CrmUi.remove(this);
    }

    @Override
    public void onCrmChanged() {
        load();
    }

    private static final class Data {
        CrmDb.Person p;
        List<CrmDb.Tag> allTags;
        Set<Long> tags = new HashSet<>();
        List<String[]> fields;
        List<CrmDb.Out> outs;
        List<CrmDb.Purchase> purchases;
        String refBy = "";
    }

    private void load() {
        if (content == null) {
            return;
        }
        Crm.IO.execute(() -> {
            Data d = new Data();
            CrmDb db = CrmDb.get();
            d.p = db.person(acc, uid);
            d.allTags = db.tags(false);
            d.tags.addAll(db.tagsOf(acc, uid));
            d.fields = db.fields(acc, uid);
            d.outs = db.outFor(acc, uid, 20);
            d.purchases = db.purchases(acc, uid);
            if (d.p != null && d.p.refUid != 0) {
                CrmDb.Person r = db.person(acc, d.p.refUid);
                if (r != null) {
                    d.refBy = r.name;
                }
            }
            AndroidUtilities.runOnUIThread(() -> render(d));
        });
    }

    private void render(Data d) {
        Context c = getParentActivity();
        if (c == null || d.p == null) {
            return;
        }
        CrmDb.Person p = d.p;
        int y = scroll.getScrollY();
        content.removeAllViews();

        // --- header
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setPadding(0, dp(4), 0, dp(8));
        BackupImageView av = new BackupImageView(c);
        av.setRoundRadius(dp(40));
        AvatarDrawable ad = new AvatarDrawable();
        TLRPC.User u = acc >= 0 ? MessagesController.getInstance(acc).getUser(uid) : null;
        if (u != null) {
            ad.setInfo(acc, u);
            av.setForUserOrChat(u, ad);
        } else {
            ad.setInfo(uid, p.name, null);
            av.setImageDrawable(ad);
        }
        head.addView(av, LayoutHelper.createLinear(80, 80));
        TextView name = CrmStyle.label(c, p.name, 24, CrmStyle.text(), true);
        name.setGravity(Gravity.CENTER);
        head.addView(name, LayoutHelper.createLinear(-2, -2, 0, 10, 0, 0));
        String line = (p.uname.isEmpty() ? "" : "@" + p.uname + "  ·  ") + (p.score >= 30 ? "🔥 hot lead " + p.score : "score " + p.score);
        head.addView(CrmStyle.label(c, line, 14, CrmStyle.text2(), false), LayoutHelper.createLinear(-2, -2, 0, 2, 0, 0));
        LinearLayout btns = new LinearLayout(c);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.addView(CrmStyle.softButton(c, "Open chat", 0, this::openChat), LayoutHelper.createLinear(0, 44, 1f, 0, 0, 5, 0));
        btns.addView(CrmStyle.softButton(c, "Quick reply", CrmStyle.TEAL, () -> {
            if (acc == currentAccount) {
                presentFragment(new com.conuse.schedule.ui.TemplatesActivity(uid));
            } else {
                openChat();
            }
        }), LayoutHelper.createLinear(0, 44, 1f, 5, 0, 0, 0));
        head.addView(btns, LayoutHelper.createLinear(-1, -2, 16, 14, 16, 0));
        content.addView(head);

        if (p.has(CrmDb.F_COMPLAINT)) {
            LinearLayout g = CrmStyle.group(c, content);
            g.setBackground(CrmStyle.round(androidx.core.graphics.ColorUtils.setAlphaComponent(CrmStyle.RED, CrmStyle.dark() ? 60 : 30), 14));
            g.addView(CrmStyle.row(c, R.drawable.msg_report, CrmStyle.RED, "Complaint / angry message", "Shown on top of your lists until you clear it", "Clear",
                    () -> Crm.IO.execute(() -> CrmData.setFlag(acc, uid, CrmDb.F_COMPLAINT, false))));
            content.addView(new View(c), LayoutHelper.createLinear(-1, 10));
        }
        if (p.has(CrmDb.F_REFUSED)) {
            LinearLayout g = CrmStyle.group(c, content);
            g.setBackground(CrmStyle.round(androidx.core.graphics.ColorUtils.setAlphaComponent(CrmStyle.ORANGE, CrmStyle.dark() ? 60 : 30), 14));
            g.addView(CrmStyle.row(c, R.drawable.msg_block, CrmStyle.ORANGE, "Said “don't message me”",
                    "Nothing automatic is sent. You decide: exclude or block them, or clear this if it was a mistake.", "Clear",
                    () -> Crm.IO.execute(() -> CrmData.setFlag(acc, uid, CrmDb.F_REFUSED, false))));
        }

        // --- summary
        content.addView(CrmStyle.groupHeader(c, "Summary"));
        LinearLayout sg = CrmStyle.group(c, content);
        TextView sum = CrmStyle.label(c, p.summary.isEmpty() ? (CrmPrefs.aiSummary() ? "No summary yet." : "Conversation summary is off in CRM Settings.") : p.summary,
                15, CrmStyle.text(), false);
        sum.setPadding(dp(16), dp(12), dp(16), dp(8));
        sum.setLineSpacing(0, 1.15f);
        sg.addView(sum);
        if (CrmPrefs.aiSummary()) {
            String when = p.summaryTs > 0 ? "Updated " + TodayPage.ago(p.summaryTs) : "";
            LinearLayout r = new LinearLayout(c);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(16), 0, dp(12), dp(10));
            r.addView(CrmStyle.label(c, when, 12.5f, CrmStyle.text2(), false), LayoutHelper.createLinear(0, -2, 1f));
            TextView b = CrmStyle.softButton(c, p.summary.isEmpty() ? "Summarize" : "Refresh", CrmStyle.INDIGO, () -> {
                sum.setText("Reading the conversation…");
                CrmAi.summarize(acc, uid, err -> {
                    if (err != null) {
                        sum.setText(err);
                    }
                });
            });
            r.addView(b, LayoutHelper.createLinear(-2, 36));
            sg.addView(r);
        }

        // --- facts
        content.addView(CrmStyle.groupHeader(c, "About"));
        LinearLayout fg = CrmStyle.group(c, content);
        fg.addView(CrmStyle.row(c, 0, 0, "First conversation", null, p.firstTs > 0 ? date(p.firstTs) : "—", null));
        fg.addView(CrmStyle.hairline(c, 16));
        fg.addView(CrmStyle.row(c, 0, 0, "Messages", null, String.format(Locale.US, "%,d (%,d from them)", p.msgs, p.ins), null));
        fg.addView(CrmStyle.hairline(c, 16));
        fg.addView(CrmStyle.row(c, 0, 0, "Last message", p.lastText, p.lastTs > 0 ? TodayPage.ago(p.lastTs) : "—", null));
        if (p.waiting()) {
            fg.addView(CrmStyle.hairline(c, 16));
            fg.addView(CrmStyle.row(c, 0, 0, "Waiting for your reply", null, TodayPage.waited(p.lastIn), null));
        }
        fg.addView(CrmStyle.hairline(c, 16));
        fg.addView(CrmStyle.row(c, 0, 0, "Price / payment questions", null, p.priceN + " / " + p.payN, null));

        // --- tags
        content.addView(CrmStyle.groupHeader(c, "Tags"));
        LinearLayout tagBox = CrmStyle.group(c, content);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(c);
        chips.setPadding(dp(10), dp(10), dp(10), dp(10));
        for (CrmDb.Tag t : d.allTags) {
            boolean on = d.tags.contains(t.id);
            TextView chip = CrmStyle.chip(c, (on ? "✓ " : "") + t.name, on, t.color);
            chip.setOnClickListener(v -> tagTapped(t, on, p));
            chips.addView(chip, LayoutHelper.createLinear(-2, 34, 3, 0, 3, 0));
        }
        hs.addView(chips);
        tagBox.addView(hs);

        // --- status
        content.addView(CrmStyle.groupHeader(c, "Status"));
        LinearLayout st = CrmStyle.group(c, content);
        st.addView(CrmStyle.switchRow(c, R.drawable.msg_payment_card, CrmStyle.PURPLE, "Purchased", p.has(CrmDb.F_PURCHASED) ? "Reminders stopped for good" : null,
                p.has(CrmDb.F_PURCHASED), on -> {
                    if (on) {
                        CrmDialogs.sale(this, p.name, p.payCourse.isEmpty() ? firstCourse(p.courses) : p.payCourse,
                                (course, amount) -> Crm.IO.execute(() -> CrmData.markPurchased(acc, uid, course, amount)));
                        AndroidUtilities.runOnUIThread(this::load, 300);
                    } else {
                        Crm.IO.execute(() -> CrmData.unmarkPurchased(acc, uid));
                    }
                }));
        st.addView(CrmStyle.hairline(c, 56));
        st.addView(CrmStyle.switchRow(c, R.drawable.msg_stats, CrmStyle.TEAL, "Payment pending",
                p.payCourse.isEmpty() ? "Chose a course and got the price, not paid yet" : "Wants: " + p.payCourse,
                p.has(CrmDb.F_PAYPENDING) && !p.has(CrmDb.F_PURCHASED), on -> {
                    Crm.IO.execute(() -> CrmData.setFlag(acc, uid, CrmDb.F_PAYPENDING, on));
                    if (on) {
                        CrmDialogs.input(this, "Which course?", null, "Course", p.payCourse.isEmpty() ? firstCourse(p.courses) : p.payCourse, false,
                                v -> Crm.IO.execute(() -> CrmData.setText(acc, uid, "pay_course", v)));
                    }
                }));
        st.addView(CrmStyle.hairline(c, 56));
        st.addView(CrmStyle.switchRow(c, R.drawable.msg_discussion, CrmStyle.BLUE, "Needs my reply", "Your own marker; it goes away when you reply",
                p.has(CrmDb.F_PENDING), on -> Crm.IO.execute(() -> CrmData.setFlag(acc, uid, CrmDb.F_PENDING, on))));
        st.addView(CrmStyle.hairline(c, 56));
        st.addView(CrmStyle.switchRow(c, R.drawable.msg_mute, CrmStyle.GRAY, "Never send reminders", "Friends, family, anyone who objects. Also no bulk messages.",
                p.has(CrmDb.F_EXCLUDED), on -> Crm.IO.execute(() -> CrmData.setFlag(acc, uid, CrmDb.F_EXCLUDED, on))));
        st.addView(CrmStyle.hairline(c, 56));
        st.addView(CrmStyle.switchRow(c, R.drawable.msg_filled_blocked, CrmStyle.RED, "Block list", "Spam / nuisance: hidden from counts, lists and every message",
                p.has(CrmDb.F_BLOCKED), on -> Crm.IO.execute(() -> CrmData.setFlag(acc, uid, CrmDb.F_BLOCKED, on))));
        if (acc >= 0) {
            st.addView(CrmStyle.hairline(c, 56));
            st.addView(CrmStyle.switchRow(c, R.drawable.msg_bots, CrmStyle.INDIGO, "No AI for this person",
                    "Their chat never goes to an AI (auto-reply, summary, tags, AI reminders). AI consent: "
                            + com.conuse.ai.ui.AiChatsActivity.consentLabel(acc, uid),
                    !com.conuse.ai.AiSettings.isChatEnabled(acc, uid), on -> com.conuse.ai.AiSettings.setChatEnabled(acc, uid, !on)));
        }

        // --- follow-up
        content.addView(CrmStyle.groupHeader(c, "Follow up"));
        LinearLayout fu = CrmStyle.group(c, content);
        String fuVal = p.followDay > 0 ? dayLabel(p.followDay) : "Not set";
        fu.addView(CrmStyle.row(c, R.drawable.msg_calendar2, CrmStyle.ORANGE, "Talk to this person", "Shows on top of Today on that day", fuVal, () ->
                CrmDialogs.choose(this, "Talk to " + p.first + "…", new CharSequence[]{"Tomorrow", "In 2 days", "In 3 days", "In a week", "In 2 weeks", "In a month", "Clear"}, i -> {
                    int[] days = {1, 2, 3, 7, 14, 30};
                    int key = i < days.length ? CrmTime.dayKey(CrmTime.addDays(System.currentTimeMillis(), days[i], null)) : 0;
                    Crm.IO.execute(() -> CrmData.setFollowUp(acc, uid, key));
                })));

        // --- notes
        content.addView(CrmStyle.groupHeader(c, "My notes"));
        LinearLayout ng = CrmStyle.group(c, content);
        ng.addView(CrmStyle.row(c, R.drawable.msg_edit, CrmStyle.GRAY, p.note.isEmpty() ? "Add a private note" : p.note, null, null, () ->
                CrmDialogs.input(this, "Private note", "Only you see this.", "", p.note, true, v -> Crm.IO.execute(() -> CrmData.setText(acc, uid, "note", v)))));
        ng.addView(CrmStyle.hairline(c, 56));
        ng.addView(CrmStyle.row(c, R.drawable.msg_folders, CrmStyle.BLUE, "Courses of interest", p.courses.isEmpty() ? null : p.courses, p.courses.isEmpty() ? "Add" : null, () ->
                CrmDialogs.input(this, "Courses of interest", "Comma separated", "", p.courses, false, v -> Crm.IO.execute(() -> CrmData.setText(acc, uid, "courses", v)))));
        ng.addView(CrmStyle.hairline(c, 56));
        String ref = !d.refBy.isEmpty() ? d.refBy : p.refName;
        ng.addView(CrmStyle.row(c, R.drawable.msg_link, CrmStyle.GREEN, "Referred by", ref.isEmpty() ? null : ref, ref.isEmpty() ? "Add" : null, () ->
                CrmDialogs.input(this, "Who sent this person?", null, "Name or @username", p.refName, false, v -> Crm.IO.execute(() -> {
                    CrmData.setText(acc, uid, "ref_name", v);
                    long r = CrmData.findByName(acc, v, uid);
                    android.content.ContentValues cv = new android.content.ContentValues();
                    cv.put("ref_uid", r);
                    CrmDb.get().update(acc, uid, cv);
                }))));
        for (String[] fd : d.fields) {
            ng.addView(CrmStyle.hairline(c, 56));
            long fid = Long.parseLong(fd[0]);
            ng.addView(CrmStyle.row(c, R.drawable.msg_info, CrmStyle.TEAL, fd[1], fd[2].isEmpty() ? null : fd[2], fd[2].isEmpty() ? "Add" : null, () ->
                    CrmDialogs.input(this, fd[1], null, fd[1], fd[2], false, v -> Crm.IO.execute(() -> {
                        CrmDb.get().setField(acc, uid, fid, v);
                        CrmUi.changed();
                    }))));
        }

        // --- purchases
        if (!d.purchases.isEmpty()) {
            content.addView(CrmStyle.groupHeader(c, "Purchases"));
            LinearLayout pg = CrmStyle.group(c, content);
            for (int i = 0; i < d.purchases.size(); i++) {
                CrmDb.Purchase pu = d.purchases.get(i);
                if (i > 0) {
                    pg.addView(CrmStyle.hairline(c, 16));
                }
                pg.addView(CrmStyle.row(c, 0, 0, pu.course.isEmpty() ? "Purchase" : pu.course, date(pu.ts), CrmData.money(pu.amount), () ->
                        CrmDialogs.confirm(this, "Delete this purchase record?", pu.course + " · " + CrmData.money(pu.amount), "Delete", true,
                                () -> Crm.IO.execute(() -> {
                                    CrmDb.get().deletePurchase(pu.id);
                                    CrmUi.changed();
                                }))));
            }
        }

        // --- reminder history
        content.addView(CrmStyle.groupHeader(c, "Messages from the CRM"));
        if (d.outs.isEmpty()) {
            content.addView(CrmStyle.footnote(c, nextReminderText(p)));
        } else {
            LinearLayout hg = CrmStyle.group(c, content);
            for (int i = 0; i < d.outs.size(); i++) {
                CrmDb.Out o = d.outs.get(i);
                if (i > 0) {
                    hg.addView(CrmStyle.hairline(c, 16));
                }
                String kind = o.kind == CrmDb.K_REMINDER ? "Reminder " + (o.stage + 1) + (o.ai ? " · AI" : "") : o.kind == CrmDb.K_BULK ? "Bulk message"
                        : o.kind == CrmDb.K_WELCOME ? "Welcome" : o.kind == CrmDb.K_BUSY ? "Busy reply" : "Message";
                String st2 = o.status == CrmDb.S_SENT ? (o.replied ? "replied ✓" : "sent") : o.status == CrmDb.S_QUEUED ? "waiting" : "not sent";
                LinearLayout r = CrmStyle.row(c, 0, 0, kind, o.text, (o.sent > 0 ? TodayPage.ago(o.sent) + " · " : "") + st2, null);
                hg.addView(r);
            }
            content.addView(CrmStyle.footnote(c, nextReminderText(p)));
        }
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private String nextReminderText(CrmDb.Person p) {
        if (!CrmPrefs.remindersOn()) {
            return "Automatic reminders are off.";
        }
        if (p.has(CrmDb.F_PURCHASED) || p.has(CrmDb.F_EXCLUDED) || p.has(CrmDb.F_BLOCKED) || p.has(CrmDb.F_REFUSED)) {
            return "No reminders for this person.";
        }
        int[] o = CrmPrefs.reminderOffsets();
        if (p.remAnchor <= 0 || p.remStage >= o.length) {
            return "No reminder planned (it starts when you write and they go quiet).";
        }
        long due = p.remAnchor + o[p.remStage] * CrmPrefs.reminderUnitMs();
        return "Next reminder (" + (p.remStage + 1) + " of " + o.length + "): " + android.text.format.DateFormat.format("d MMM, HH:mm", due)
                + " or later, inside sending hours — only if they stay quiet.";
    }

    private void tagTapped(CrmDb.Tag t, boolean on, CrmDb.Person p) {
        if (t.id == CrmDb.TAG_PURCHASED && !on) {
            CrmDialogs.sale(this, p.name, p.payCourse.isEmpty() ? firstCourse(p.courses) : p.payCourse,
                    (course, amount) -> Crm.IO.execute(() -> CrmData.markPurchased(acc, uid, course, amount)));
            return;
        }
        Crm.IO.execute(() -> CrmData.setTag(acc, uid, t.id, !on));
    }

    private static String firstCourse(String courses) {
        if (TextUtils.isEmpty(courses)) {
            return "";
        }
        int i = courses.indexOf(',');
        return i > 0 ? courses.substring(0, i).trim() : courses.trim();
    }

    private void openChat() {
        if (acc != currentAccount) {
            CrmDialogs.info(this, "Other account", "This person writes to another of your accounts. Switch to that account first.");
            return;
        }
        Bundle args = new Bundle();
        args.putLong("user_id", uid);
        presentFragment(new ChatActivity(args));
    }

    private static String date(long ts) {
        return android.text.format.DateFormat.format("d MMM yyyy", ts).toString();
    }

    private static String dayLabel(int key) {
        int today = CrmTime.dayKey(System.currentTimeMillis());
        if (key == today) {
            return "Today";
        }
        if (key < today) {
            return "Overdue";
        }
        int y = key / 10000, m = key / 100 % 100, d = key % 100;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(y, m - 1, d);
        return android.text.format.DateFormat.format("EEE d MMM", cal).toString();
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.database.Cursor;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmDb;
import com.conuse.crm.CrmPrefs;
import com.conuse.crm.CrmSender;
import com.conuse.crm.CrmUi;
import com.conuse.crm.core.CrmTime;
import com.conuse.crm.core.NameFill;
import com.conuse.crm.core.Pacing;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A bulk message to a hand-picked selection or to everyone with a tag. It is queued and sent
 * gradually (window, daily limit, gap), each with the person's name. People who are blocked,
 * excluded, said no, or (by default) already purchased are left out.
 */
public class ComposeActivity extends BaseFragment {

    private final List<long[]> picked;
    private final Long tagId;
    private final List<long[]> people = new ArrayList<>();
    private boolean skipPurchased = true;
    private int startChoice;
    private EditText text, name;
    private TextView count, preview;
    private String sampleFirst = "Rahul", sampleFull = "Rahul Sharma";

    public ComposeActivity(List<long[]> picked, Long tagId) {
        this.picked = picked;
        this.tagId = tagId;
    }

    @Override
    public View createView(Context c) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle("New message");
        actionBar.setBackgroundColor(CrmStyle.bg());
        actionBar.setItemsColor(CrmStyle.text(), false);
        actionBar.setTitleColor(CrmStyle.text());
        actionBar.setCastShadows(false);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        ScrollView sv = new ScrollView(c);
        sv.setBackgroundColor(CrmStyle.bg());
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, dp(40));
        sv.addView(col);

        col.addView(CrmStyle.groupHeader(c, "Who"));
        LinearLayout who = CrmStyle.group(c, col);
        count = CrmStyle.label(c, "Counting…", 16, CrmStyle.text(), true);
        count.setPadding(dp(16), dp(14), dp(16), dp(4));
        who.addView(count);
        who.addView(CrmStyle.switchRow(c, 0, 0, "Skip people who already purchased", null, true, on -> {
            skipPurchased = on;
            load();
        }));
        who.addView(CrmStyle.hairline(c, 16));
        who.addView(CrmStyle.row(c, 0, 0, "Review and remove people", "Anyone you remove never gets this message", null, this::review));
        col.addView(CrmStyle.footnote(c, "Blocked, excluded and people who said “don't message me” are always left out."));

        col.addView(CrmStyle.groupHeader(c, "Message"));
        LinearLayout msg = CrmStyle.group(c, col);
        name = CrmDialogs.field(c, "Name (only for you), e.g. New course launch", "", false, false);
        msg.addView(name, LayoutHelper.createLinear(-1, -2, 12, 12, 12, 8));
        text = CrmDialogs.field(c, "Write your message. {name} = first name", "", true, false);
        text.setMinLines(5);
        msg.addView(text, LayoutHelper.createLinear(-1, -2, 12, 0, 12, 12));
        text.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                updatePreview();
            }
        });
        preview = CrmStyle.label(c, "", 14, CrmStyle.text2(), false);
        preview.setPadding(dp(16), 0, dp(16), dp(12));
        msg.addView(preview);
        col.addView(CrmStyle.footnote(c, "Without {name}, your greeting line (" + CrmPrefs.greeting() + ") is added on top, with each person's name."));

        col.addView(CrmStyle.groupHeader(c, "When"));
        LinearLayout when = CrmStyle.group(c, col);
        TextView startView = CrmStyle.label(c, "", 15, CrmStyle.text(), false);
        String[] starts = {"Start now (inside 9 AM–9 PM)", "Start tomorrow morning", "Start in 2 days"};
        when.addView(CrmStyle.row(c, R.drawable.msg_calendar2, CrmStyle.ORANGE, "Start", null, starts[0], () ->
                CrmDialogs.choose(this, "Start", starts, i -> {
                    startChoice = i;
                    ((TextView) ((LinearLayout) when.getChildAt(0)).getChildAt(2)).setText(starts[i]);
                })));
        Pacing.Rules r = CrmPrefs.rules();
        col.addView(CrmStyle.footnote(c, String.format(Locale.US, "Sent one by one, at least %d min apart, only %s–%s, at most %d a day (shared with reminders). Change these in CRM Settings.",
                r.minGapMs / CrmTime.MIN, CrmDialogs.minutesToTime(r.windowStartMin), CrmDialogs.minutesToTime(r.windowEndMin), r.dailyLimit)));

        TextView go = CrmStyle.bigButton(c, "Schedule", 0, this::schedule);
        col.addView(go, LayoutHelper.createLinear(-1, 50, 16, 20, 16, 0));
        fragmentView = sv;
        load();
        updatePreview();
        return fragmentView;
    }

    private void updatePreview() {
        String t = text.getText().toString();
        preview.setText(t.trim().isEmpty() ? "" : "Preview: " + NameFill.fill(t, sampleFirst, sampleFull, CrmPrefs.greeting()));
    }

    private final java.util.Set<String> takenOut = new java.util.HashSet<>();

    private void load() {
        Crm.IO.execute(() -> {
            List<long[]> out = new ArrayList<>();
            CrmDb db = CrmDb.get();
            int skip = CrmDb.F_BLOCKED | CrmDb.F_EXCLUDED | CrmDb.F_REFUSED | (skipPurchased ? CrmDb.F_PURCHASED : 0);
            if (tagId != null) {
                StringBuilder slots = new StringBuilder();
                for (int a : Crm.trackedSlots()) {
                    slots.append(slots.length() == 0 ? "" : ",").append(a);
                }
                try (Cursor cur = db.getReadableDatabase().rawQuery("SELECT p.acc, p.uid FROM person p JOIN ptag t ON t.acc=p.acc AND t.uid=p.uid WHERE t.tag=? AND (p.flags & "
                        + skip + ")=0 AND p.acc IN (" + slots + ")", CrmDb.args(tagId))) {
                    while (cur.moveToNext()) {
                        out.add(new long[]{cur.getInt(0), cur.getLong(1)});
                    }
                }
            } else if (picked != null) {
                for (long[] k : picked) {
                    CrmDb.Person p = db.person((int) k[0], k[1]);
                    if (p != null && p.acc >= 0 && (p.flags & skip) == 0) {
                        out.add(k);
                    }
                }
            }
            CrmDb.Person sample = out.isEmpty() ? null : db.person((int) out.get(0)[0], out.get(0)[1]);
            AndroidUtilities.runOnUIThread(() -> {
                // whoever the owner took out by hand stays out, whatever is switched afterwards
                for (java.util.Iterator<long[]> it = out.iterator(); it.hasNext(); ) {
                    long[] k = it.next();
                    if (takenOut.contains(k[0] + ":" + k[1])) {
                        it.remove();
                    }
                }
                synchronized (people) {
                    people.clear();
                    people.addAll(out);
                }
                if (sample != null) {
                    sampleFirst = sample.first;
                    sampleFull = sample.name;
                }
                count.setText(out.size() == 1 ? "1 person" : String.format(Locale.US, "%,d people", out.size()));
                updatePreview();
            });
        });
    }

    private void review() {
        List<long[]> copy;
        synchronized (people) {
            copy = new ArrayList<>(people);
        }
        presentFragment(new RecipientsActivity(copy, removed -> {
            takenOut.addAll(removed);
            synchronized (people) {
                for (java.util.Iterator<long[]> it = people.iterator(); it.hasNext(); ) {
                    long[] k = it.next();
                    if (removed.contains(k[0] + ":" + k[1])) {
                        it.remove();
                    }
                }
                count.setText(String.format(Locale.US, "%,d people", people.size()));
            }
        }));
    }

    private void schedule() {
        String body = text.getText().toString().trim();
        if (body.isEmpty()) {
            text.requestFocus();
            return;
        }
        List<long[]> list;
        synchronized (people) {
            list = new ArrayList<>(people);
        }
        if (list.isEmpty()) {
            CrmDialogs.info(this, "Nobody to send to", "Everyone in this selection is blocked, excluded, said no, or already purchased.");
            return;
        }
        long now = System.currentTimeMillis();
        long start = startChoice == 0 ? now : CrmTime.addDays(now, startChoice, null) + CrmPrefs.rules().windowStartMin * CrmTime.MIN;
        String title = name.getText().toString().trim();
        if (title.isEmpty()) {
            title = body.length() > 30 ? body.substring(0, 30) + "…" : body;
        }
        int perDay = Math.max(1, CrmPrefs.rules().dailyLimit);
        int days = (list.size() + perDay - 1) / perDay;
        String t = title;
        CrmDialogs.confirm(this, "Schedule for " + list.size() + " people?",
                "At most " + perDay + " a day, so this takes about " + days + (days == 1 ? " day" : " days") + ". You can pause, cancel or remove people any time in Send.",
                "Schedule", false, () -> Crm.IO.execute(() -> {
                    CrmDb.get().addCamp(t, body, start, list);
                    CrmSender.reschedule();
                    CrmUi.changed();
                    AndroidUtilities.runOnUIThread(this::finishFragment);
                }));
    }
}

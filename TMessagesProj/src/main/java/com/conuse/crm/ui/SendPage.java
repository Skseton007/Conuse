/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmData;
import com.conuse.crm.CrmDb;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;

import java.util.List;
import java.util.Locale;

/** Send: bulk messages (by tag or hand-picked), wake up cold leads, quick replies, campaigns. */
final class SendPage implements CrmActivity.Page {

    private final CrmActivity f;
    private ScrollView scroll;
    private LinearLayout content;

    SendPage(CrmActivity f) {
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
            List<CrmDb.Camp> camps = CrmDb.get().camps();
            List<CrmDb.Tag> tags = CrmDb.get().tags(true);
            CrmData.Stats s = CrmData.stats();
            AndroidUtilities.runOnUIThread(() -> render(camps, tags, s));
        });
    }

    private void render(List<CrmDb.Camp> camps, List<CrmDb.Tag> tags, CrmData.Stats s) {
        Context c = f.getParentActivity();
        if (c == null) {
            return;
        }
        content.removeAllViews();
        content.addView(CrmStyle.groupHeader(c, "New message"));
        LinearLayout g = CrmStyle.group(c, content);
        g.addView(CrmStyle.row(c, R.drawable.msg_folders, CrmStyle.BLUE, "To everyone with a tag", "e.g. tell all “Interested” about a new course", null, () -> {
            CharSequence[] names = new CharSequence[tags.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = tags.get(i).name + "  ·  " + tags.get(i).count;
            }
            CrmDialogs.choose(f, "Send to tag", names, i -> f.presentFragment(new ComposeActivity(null, tags.get(i).id)));
        }));
        g.addView(CrmStyle.hairline(c, 56));
        g.addView(CrmStyle.row(c, R.drawable.msg_contacts, CrmStyle.INDIGO, "To people you pick", "Select in People (long-press or Select), then Actions → Send", null,
                () -> f.showPeople(CrmDb.L_ALL)));
        g.addView(CrmStyle.hairline(c, 56));
        g.addView(CrmStyle.row(c, R.drawable.msg_retry, CrmStyle.ORANGE, "Wake up cold leads", "People you haven't talked to for months", null,
                () -> f.showPeople(CrmDb.L_COLD)));
        g.addView(CrmStyle.hairline(c, 56));
        g.addView(CrmStyle.row(c, R.drawable.msg_saved, CrmStyle.TEAL, "Quick replies", "Saved replies (price, payment, demo…) — one tap in any chat", null,
                () -> f.presentFragment(new com.conuse.schedule.ui.TemplatesActivity())));

        content.addView(CrmStyle.groupHeader(c, "Which reminder works better"));
        LinearLayout st = CrmStyle.group(c, content);
        st.addView(CrmStyle.row(c, R.drawable.msg_edit, CrmStyle.GRAY, "Your fixed text", s.fixedSent + " sent", s.fixedReplied + " replied" + TodayPage.pct(s.fixedReplied, s.fixedSent), null));
        st.addView(CrmStyle.hairline(c, 56));
        st.addView(CrmStyle.row(c, R.drawable.msg_bots, CrmStyle.INDIGO, "AI-written", s.aiSent + " sent", s.aiReplied + " replied" + TodayPage.pct(s.aiReplied, s.aiSent), null));

        content.addView(CrmStyle.groupHeader(c, "Scheduled messages"));
        if (camps.isEmpty()) {
            content.addView(CrmStyle.footnote(c, "Nothing scheduled yet."));
        } else {
            LinearLayout cg = CrmStyle.group(c, content);
            for (int i = 0; i < camps.size(); i++) {
                CrmDb.Camp k = camps.get(i);
                if (i > 0) {
                    cg.addView(CrmStyle.hairline(c, 14));
                }
                String state = k.status == CrmDb.C_PAUSED ? "Paused" : k.status == CrmDb.C_CANCELLED ? "Cancelled" : k.queued == 0 ? "Done" : "Sending";
                String sub = String.format(Locale.US, "%d/%d sent · %d replied · %d waiting%s", k.sent, k.total, k.replied, k.queued,
                        k.skipped > 0 ? " · " + k.skipped + " not sent" : "");
                cg.addView(CrmStyle.row(c, 0, 0, k.name, sub, state, () -> f.presentFragment(new RecipientsActivity(k.id))));
            }
        }
    }
}

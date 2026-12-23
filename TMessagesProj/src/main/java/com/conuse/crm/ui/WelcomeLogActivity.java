/*
 * Conuse - unofficial Telegram client. GPL v2 or later.
 */
package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmUi;
import com.conuse.crm.Welcome;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.List;

/** Who got the welcome message, who is still waiting for it and who did not get it, with the reason. */
public class WelcomeLogActivity extends BaseFragment implements CrmUi.Listener {

    private LinearLayout content;

    @Override
    public View createView(Context c) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle("Welcome messages");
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
        ScrollView scroll = new ScrollView(c);
        scroll.setBackgroundColor(CrmStyle.bg());
        content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(24));
        scroll.addView(content);
        fragmentView = scroll;
        onCrmChanged();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        CrmUi.add(this);
        onCrmChanged();
    }

    @Override
    public void onPause() {
        super.onPause();
        CrmUi.remove(this);
    }

    @Override
    public void onCrmChanged() {
        Crm.IO.execute(() -> {
            List<Welcome.Entry> list = Welcome.recent(100);
            AndroidUtilities.runOnUIThread(() -> render(list));
        });
    }

    private void render(List<Welcome.Entry> list) {
        Context c = getParentActivity();
        if (c == null || content == null) {
            return;
        }
        content.removeAllViews();
        content.addView(CrmStyle.footnote(c, "Everybody who writes for the first time, or again after 7 days without a message, gets the welcome at once. "
                + "Without internet it waits here and goes out as soon as possible."));
        if (list.isEmpty()) {
            content.addView(CrmStyle.footnote(c, "Nobody yet since this version was installed."));
            return;
        }
        LinearLayout g = CrmStyle.group(c, content);
        for (int i = 0; i < list.size(); i++) {
            Welcome.Entry e = list.get(i);
            if (i > 0) {
                g.addView(CrmStyle.hairline(c, 14));
            }
            String when = DateUtils.formatDateTime(c, e.ts, DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_ALL);
            String sub, value;
            if (e.state == Welcome.SENT) {
                value = "Sent";
                sub = "Wrote " + when + " · sent after " + Math.max(1, (e.doneTs - e.ts) / 1000) + " s";
            } else if (e.state == Welcome.SKIP) {
                value = "Not sent";
                sub = "Wrote " + when + " · " + e.why;
            } else {
                value = "Waiting";
                sub = "Wrote " + when + (e.why.isEmpty() ? "" : " · " + e.why);
            }
            g.addView(CrmStyle.row(c, 0, 0, e.name.isEmpty() ? String.valueOf(e.uid) : e.name, sub, value,
                    () -> presentFragment(new CrmProfileActivity(e.acc, e.uid))));
        }
    }
}

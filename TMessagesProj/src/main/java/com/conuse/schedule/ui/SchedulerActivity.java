/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule.ui;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.conuse.schedule.Schedules;
import com.conuse.schedule.core.Recurrence;
import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/** Scheduled messages and posts: list, add, delete. */
public class SchedulerActivity extends BaseFragment {

    private LinearLayout list;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_sch_title));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];
        content.addView(Ui.info(context, context.getString(R.string.conuse_sch_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_sch_repeat_warning)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_sch_info_hinglish)));
        list = Ui.card(context, content);
        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_sch_new), true,
                () -> presentFragment(new ScheduleEditActivity()))));
        Schedules.topUp();
        build(context);
        return fragmentView;
    }

    static String repeatLabel(Context c, Recurrence.Repeat r) {
        switch (r) {
            case DAILY:
                return c.getString(R.string.conuse_sch_daily);
            case WEEKLY:
                return c.getString(R.string.conuse_sch_weekly);
            default:
                return c.getString(R.string.conuse_sch_once);
        }
    }

    private void build(Context context) {
        list.removeAllViews();
        list.addView(Ui.header(context, context.getString(R.string.conuse_sch_list)));
        List<Schedules.Schedule> all = Schedules.list();
        if (all.isEmpty()) {
            list.addView(Ui.small(context, context.getString(R.string.conuse_sch_empty), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (int i = 0; i < all.size(); i++) {
            Schedules.Schedule s = all.get(i);
            long next = s.next(now);
            String when = next < 0 ? context.getString(R.string.conuse_sch_sent) : df.format(new Date(next * 1000L));
            String value = repeatLabel(context, s.repeat) + " · " + when;
            String title = s.chatTitle + (s.repeat != Recurrence.Repeat.NONE ? " (" + context.getString(R.string.conuse_sch_booked, s.bookedAhead(now)) + ")" : "");
            View row = Ui.rowValue(context, title, value, R.drawable.msg_calendar2, i < all.size() - 1, () -> options(context, s));
            list.addView(row);
        }
    }

    private void options(Context context, Schedules.Schedule s) {
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(s.chatTitle);
        String text = s.text == null || s.text.isEmpty() ? context.getString(R.string.conuse_sch_template_content) : s.text;
        b.setMessage(text);
        b.setPositiveButton(context.getString(R.string.conuse_sch_delete), (d, w) -> {
            Schedules.delete(s.id);
            build(context);
        });
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (list != null && getParentActivity() != null) {
            build(getParentActivity());
        }
    }
}

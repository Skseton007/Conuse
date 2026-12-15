/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.schedule.Schedules;
import com.conuse.schedule.Templates;
import com.conuse.schedule.core.Recurrence;
import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Calendar;
import java.util.List;

/** New schedule: chat, message (typed or a template), date and time, repeat. */
public class ScheduleEditActivity extends BaseFragment {

    private long dialogId;
    private String chatTitle;
    private long templateId;
    private Recurrence.Repeat repeat = Recurrence.Repeat.NONE;
    private final Calendar when = Calendar.getInstance();
    private LinearLayout card;
    private EditText text;

    @Override
    public View createView(Context context) {
        when.add(Calendar.HOUR_OF_DAY, 1);
        when.set(Calendar.MINUTE, 0);
        when.set(Calendar.SECOND, 0);
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_sch_new));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];
        card = Ui.card(context, content);
        LinearLayout msg = Ui.card(context, content);
        msg.addView(Ui.header(context, context.getString(R.string.conuse_tpl_message)));
        text = Ui.edit(context, context.getString(R.string.conuse_sch_text_hint), "", true);
        text.setMinLines(3);
        msg.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 8));
        content.addView(Ui.info(context, context.getString(R.string.conuse_sch_repeat_warning)));
        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_sch_save), true, this::save)));
        build(context);
        return fragmentView;
    }

    private void build(Context context) {
        card.removeAllViews();
        card.addView(Ui.header(context, context.getString(R.string.conuse_sch_where_when)));
        card.addView(Ui.rowValue(context, context.getString(R.string.conuse_sch_chat), chatTitle == null ? context.getString(R.string.conuse_ch_choose) : chatTitle,
                R.drawable.msg_channel, true, () -> ChatPicker.pick(this, (id, title) -> {
                    dialogId = id;
                    chatTitle = title;
                    build(context);
                })));
        Templates.Template t = templateId == 0 ? null : Templates.get(templateId);
        card.addView(Ui.rowValue(context, context.getString(R.string.conuse_sch_template), t == null ? context.getString(R.string.conuse_sch_none) : t.label(),
                R.drawable.msg_saved, true, () -> pickTemplate(context)));
        card.addView(Ui.rowValue(context, context.getString(R.string.conuse_sch_date),
                DateFormat.getMediumDateFormat(context).format(when.getTime()), R.drawable.msg_calendar2, true, () -> {
                    new DatePickerDialog(context, (v, y, m, d) -> {
                        when.set(y, m, d);
                        build(context);
                    }, when.get(Calendar.YEAR), when.get(Calendar.MONTH), when.get(Calendar.DAY_OF_MONTH)).show();
                }));
        card.addView(Ui.rowValue(context, context.getString(R.string.conuse_sch_time),
                DateFormat.getTimeFormat(context).format(when.getTime()), R.drawable.msg_recent, true, () -> {
                    new TimePickerDialog(context, (v, h, min) -> {
                        when.set(Calendar.HOUR_OF_DAY, h);
                        when.set(Calendar.MINUTE, min);
                        when.set(Calendar.SECOND, 0);
                        build(context);
                    }, when.get(Calendar.HOUR_OF_DAY), when.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show();
                }));
        card.addView(Ui.rowValue(context, context.getString(R.string.conuse_sch_repeat), SchedulerActivity.repeatLabel(context, repeat),
                R.drawable.msg_retry, false, () -> {
                    CharSequence[] items = {
                            SchedulerActivity.repeatLabel(context, Recurrence.Repeat.NONE),
                            SchedulerActivity.repeatLabel(context, Recurrence.Repeat.DAILY),
                            SchedulerActivity.repeatLabel(context, Recurrence.Repeat.WEEKLY)};
                    AlertDialog.Builder b = new AlertDialog.Builder(context);
                    b.setItems(items, (d, which) -> {
                        repeat = Recurrence.Repeat.values()[which];
                        build(context);
                    });
                    showDialog(b.create());
                }));
    }

    private void pickTemplate(Context context) {
        List<Templates.Template> all = Templates.list();
        CharSequence[] items = new CharSequence[all.size() + 1];
        items[0] = context.getString(R.string.conuse_sch_none);
        for (int i = 0; i < all.size(); i++) {
            items[i + 1] = all.get(i).label();
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_sch_template));
        b.setItems(items, (d, which) -> {
            templateId = which == 0 ? 0 : all.get(which - 1).id;
            build(context);
        });
        showDialog(b.create());
    }

    private void save() {
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        String body = text.getText().toString();
        if (dialogId == 0) {
            alert(c, c.getString(R.string.conuse_sch_need_chat));
            return;
        }
        if (body.trim().isEmpty() && templateId == 0) {
            alert(c, c.getString(R.string.conuse_sch_need_text));
            return;
        }
        long first = when.getTimeInMillis() / 1000L;
        if (first < System.currentTimeMillis() / 1000L + Recurrence.MIN_LEAD_SEC) {
            alert(c, c.getString(R.string.conuse_sch_need_future));
            return;
        }
        Schedules.Schedule s = new Schedules.Schedule();
        s.account = currentAccount;
        s.dialogId = dialogId;
        s.chatTitle = chatTitle;
        s.text = body;
        s.templateId = templateId;
        s.firstAt = first;
        s.repeat = repeat;
        Schedules.add(s);
        finishFragment();
    }

    private void alert(Context c, String msg) {
        AlertDialog.Builder b = new AlertDialog.Builder(c);
        b.setMessage(msg);
        b.setPositiveButton(org.telegram.messenger.LocaleController.getString(R.string.OK), null);
        showDialog(b.create());
    }
}

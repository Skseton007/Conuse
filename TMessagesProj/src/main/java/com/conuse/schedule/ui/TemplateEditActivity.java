/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.schedule.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.schedule.Templates;
import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

/** Create or edit one template: title, text, optional photo or file (picked with Android's file picker). */
public class TemplateEditActivity extends BaseFragment {

    private static final int PICK_FILE = 7301;
    private final long id;
    private Templates.Template template;
    private String originalFile = "";
    private final java.util.List<String> tempFiles = new java.util.ArrayList<>();
    private boolean saved;
    private EditText title;
    private EditText text;
    private LinearLayout fileCard;

    public TemplateEditActivity(long id) {
        this.id = id;
    }

    @Override
    public View createView(Context context) {
        template = id == 0 ? null : Templates.get(id);
        if (template == null) {
            template = new Templates.Template();
        }
        originalFile = template.file == null ? "" : template.file;
        Ui.setupActionBar(this, actionBar, context.getString(id == 0 ? R.string.conuse_tpl_new : R.string.conuse_tpl_edit));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];

        LinearLayout card = Ui.card(context, content);
        card.addView(Ui.header(context, context.getString(R.string.conuse_tpl_message)));
        title = Ui.edit(context, context.getString(R.string.conuse_tpl_title_hint), template.title, false);
        card.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));
        text = Ui.edit(context, context.getString(R.string.conuse_tpl_text_hint), template.text, true);
        text.setMinLines(4);
        card.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 8));

        fileCard = Ui.card(context, content);
        buildFile(context);

        content.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_tpl_save), true, this::save)));
        return fragmentView;
    }

    private void buildFile(Context context) {
        fileCard.removeAllViews();
        fileCard.addView(Ui.header(context, context.getString(R.string.conuse_tpl_file_header)));
        String value = template.hasFile() ? template.fileName : context.getString(R.string.conuse_tpl_no_file);
        fileCard.addView(Ui.rowValue(context, context.getString(R.string.conuse_tpl_attach), value, R.drawable.msg_photos, template.hasFile(), () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            try {
                getParentActivity().startActivityForResult(i, PICK_FILE);
            } catch (Exception ignore) {
            }
        }));
        if (template.hasFile()) {
            fileCard.addView(Ui.row(context, context.getString(R.string.conuse_tpl_remove_file), R.drawable.msg_delete, false, () -> {
                template.file = "";
                template.fileName = "";
                template.mime = "";
                template.photo = false;
                buildFile(context);
            }));
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode == PICK_FILE && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            if (Templates.attach(template, data.getData())) {
                tempFiles.add(template.file);
                if (getParentActivity() != null) {
                    buildFile(getParentActivity());
                }
            }
        }
    }

    private void save() {
        template.title = title.getText().toString().trim();
        template.text = text.getText().toString();
        if (template.text.trim().isEmpty() && !template.hasFile()) {
            text.setError(getParentActivity().getString(R.string.conuse_tpl_need_content));
            return;
        }
        Templates.save(template);
        saved = true;
        if (!originalFile.isEmpty() && !originalFile.equals(template.file)) {
            Templates.deleteFile(originalFile);
        }
        for (String tmp : tempFiles) {
            if (!tmp.equals(template.file)) {
                Templates.deleteFile(tmp);
            }
        }
        finishFragment();
    }

    @Override
    public void onFragmentDestroy() {
        if (!saved) {
            for (String tmp : tempFiles) {
                Templates.deleteFile(tmp);
            }
        }
        super.onFragmentDestroy();
    }
}

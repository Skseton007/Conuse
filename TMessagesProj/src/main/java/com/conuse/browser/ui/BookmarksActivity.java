/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.data.Profiles;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.List;

/** Bookmarks with folders: open, add folder, edit, move to folder, delete (long-press). */
public class BookmarksActivity extends ScreenActivity {

    private long folder = 0;
    private final List<Long> trail = new ArrayList<>();
    private final List<String> trailNames = new ArrayList<>();

    @Override
    protected String screenTitle() {
        return "Bookmarks";
    }

    @Override
    protected void build() {
        if (actions.getChildCount() == 0) {
            addAction(R.drawable.msg_folders, () -> editFolder(null));
        }
        setScreenTitle(trailNames.isEmpty() ? "Bookmarks" : trailNames.get(trailNames.size() - 1));
        LinearLayout list = section(null);
        String profile = Profiles.current();
        List<BrowserDb.Page> rows = BrowserDb.get().bookmarks(profile, folder);
        if (rows.isEmpty()) {
            info(list, folder == 0 ? "No bookmarks yet. Use the bookmark button in the browser menu." : "This folder is empty.");
        }
        for (BrowserDb.Page p : rows) {
            if (p.folder) {
                row(list, p.label(), "Folder", R.drawable.msg_folders, () -> {
                    trail.add(folder);
                    trailNames.add(p.label());
                    folder = p.id;
                    refresh();
                }, () -> folderMenu(p));
            } else {
                row(list, p.label(), p.url, 0, () -> {
                    BrowserHostActivity.open(this, p.url);
                    finish();
                }, () -> bookmarkMenu(p));
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (!trail.isEmpty()) {
            folder = trail.remove(trail.size() - 1);
            trailNames.remove(trailNames.size() - 1);
            refresh();
            return;
        }
        super.onBackPressed();
    }

    private EditText field(String hint, String value, boolean url) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        if (url) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        return e;
    }

    private LinearLayout box(EditText... fields) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(22), dp(4), dp(22), 0);
        for (EditText f : fields) b.addView(f);
        return b;
    }

    private void editFolder(BrowserDb.Page p) {
        EditText name = field("Folder name", p == null ? "" : p.title, false);
        new AlertDialog.Builder(this)
                .setTitle(p == null ? "New folder" : "Rename folder")
                .setView(box(name))
                .setPositiveButton("Save", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) return;
                    if (p == null) BrowserDb.get().addBookmark(Profiles.current(), folder, n, null, true);
                    else BrowserDb.get().updateBookmark(p.id, n, null, p.parent);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void folderMenu(BrowserDb.Page p) {
        new AlertDialog.Builder(this)
                .setTitle(p.label())
                .setItems(new CharSequence[]{"Rename", "Move to folder", "Delete folder"}, (d, which) -> {
                    if (which == 0) editFolder(p);
                    else if (which == 1) moveTo(p);
                    else new AlertDialog.Builder(this)
                                .setTitle("Delete folder?")
                                .setMessage("The folder and all bookmarks in it will be deleted.")
                                .setPositiveButton("Delete", (d2, w2) -> {
                                    BrowserDb.get().deleteBookmark(p.id);
                                    refresh();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                })
                .show();
    }

    private void bookmarkMenu(BrowserDb.Page p) {
        new AlertDialog.Builder(this)
                .setTitle(p.label())
                .setItems(new CharSequence[]{"Open in new tab", "Edit", "Move to folder", "Delete"}, (d, which) -> {
                    if (which == 0) {
                        BrowserHostActivity.open(this, p.url);
                        finish();
                    } else if (which == 1) {
                        EditText name = field("Name", p.title, false);
                        EditText url = field("Address", p.url, true);
                        new AlertDialog.Builder(this).setTitle("Edit bookmark").setView(box(name, url))
                                .setPositiveButton("Save", (d2, w2) -> {
                                    BrowserDb.get().updateBookmark(p.id, name.getText().toString().trim(), BrowserStore.resolve(url.getText().toString()), p.parent);
                                    refresh();
                                })
                                .setNegativeButton("Cancel", null).show();
                    } else if (which == 2) {
                        moveTo(p);
                    } else {
                        BrowserDb.get().deleteBookmark(p.id);
                        refresh();
                    }
                })
                .show();
    }

    private void moveTo(BrowserDb.Page p) {
        List<BrowserDb.Page> all = BrowserDb.get().allBookmarks(Profiles.current());
        List<Long> ids = new ArrayList<>();
        List<CharSequence> names = new ArrayList<>();
        ids.add(0L);
        names.add("Bookmarks (top level)");
        for (BrowserDb.Page f : all) {
            if (f.folder && f.id != p.id) {
                ids.add(f.id);
                names.add(f.label());
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Move to")
                .setItems(names.toArray(new CharSequence[0]), (d, which) -> {
                    BrowserDb.get().updateBookmark(p.id, p.title, p.folder ? null : p.url, ids.get(which));
                    refresh();
                })
                .show();
    }
}

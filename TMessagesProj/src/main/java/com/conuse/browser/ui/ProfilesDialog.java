/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.browser.data.Profiles;

import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.List;

/**
 * Switch, add, rename and delete browser profiles. Each profile has its own cookies, site data,
 * history, bookmarks, favourites, site settings and passwords; new tabs use the current profile.
 */
final class ProfilesDialog {

    private ProfilesDialog() {
    }

    static void show(Activity a) {
        List<Profiles.Profile> list = Profiles.list();
        String current = Profiles.current();
        CharSequence[] names = new CharSequence[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            names[i] = (list.get(i).id.equals(current) ? "✓  " : "     ") + list.get(i).name;
        }
        names[list.size()] = "+  Add profile";
        new AlertDialog.Builder(a)
                .setTitle("Profiles")
                .setItems(names, (d, which) -> {
                    if (which == list.size()) {
                        edit(a, null);
                        return;
                    }
                    Profiles.Profile p = list.get(which);
                    if (p.id.equals(current)) {
                        manage(a, p);
                    } else {
                        Profiles.setCurrent(p.id);
                        Toast.makeText(a, "Profile \"" + p.name + "\": new tabs use it", Toast.LENGTH_SHORT).show();
                        if (a instanceof ScreenActivity) ((ScreenActivity) a).refresh();
                    }
                })
                .show();
    }

    private static void manage(Activity a, Profiles.Profile p) {
        if (Profiles.DEFAULT.equals(p.id)) {
            Toast.makeText(a, "This is the default profile", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(a)
                .setTitle(p.name)
                .setItems(new CharSequence[]{"Rename", "Delete profile"}, (d, which) -> {
                    if (which == 0) {
                        edit(a, p);
                    } else {
                        new AlertDialog.Builder(a)
                                .setTitle("Delete \"" + p.name + "\"?")
                                .setMessage("Its history, bookmarks, favourites, site settings and passwords will be deleted. This can't be undone.")
                                .setPositiveButton("Delete", (d2, w2) -> {
                                    String ctx = Profiles.contextId(p.id);
                                    Profiles.remove(p.id);
                                    if (ctx != null && com.conuse.browser.engine.BrowserEngine.EngineFactory.usesGecko()) {
                                        com.conuse.browser.engine.gecko.GeckoHost.get().runtime().getStorageController().clearDataForSessionContext(ctx);
                                    }
                                    if (a instanceof ScreenActivity) ((ScreenActivity) a).refresh();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .show();
    }

    private static void edit(Activity a, Profiles.Profile p) {
        EditText e = new EditText(a);
        e.setHint("Profile name (e.g. Work)");
        e.setText(p == null ? "" : p.name);
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        LinearLayout box = new LinearLayout(a);
        box.setPadding(dp(22), dp(4), dp(22), 0);
        box.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(a)
                .setTitle(p == null ? "New profile" : "Rename profile")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String n = e.getText().toString().trim();
                    if (n.isEmpty()) return;
                    if (p == null) {
                        Profiles.Profile np = Profiles.add(n);
                        Profiles.setCurrent(np.id);
                        Toast.makeText(a, "Profile \"" + n + "\" created; new tabs use it", Toast.LENGTH_SHORT).show();
                    } else {
                        Profiles.rename(p.id, n);
                    }
                    if (a instanceof ScreenActivity) ((ScreenActivity) a).refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

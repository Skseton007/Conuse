/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.data.BrowserDb;
import com.conuse.browser.data.Profiles;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * The page every new tab starts with: a search box and a grid of favourite sites (tap to open,
 * long-press to edit, remove or move, "+" to add). Favourites belong to the current profile.
 */
final class NewTabPage extends ScrollView {

    interface Host {
        void open(String url);

        void search();
    }

    private static final int COLUMNS = 4;
    private final Host host;
    private final LinearLayout content;
    private boolean incognito;

    NewTabPage(Context context, Host host) {
        super(context);
        this.host = host;
        setFillViewport(true);
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(48), dp(16), dp(24));
        addView(content);
    }

    private static void seedDefaults(String profile) {
        if (!BrowserStore.bundledInstalled("favourites_" + profile)) {
            BrowserStore.setBundledInstalled("favourites_" + profile);
            if (BrowserDb.get().favourites(profile).isEmpty()) {
                BrowserDb.get().addFavourite(profile, "https://m.youtube.com/", "YouTube", null);
                BrowserDb.get().addFavourite(profile, "https://duckduckgo.com/", "DuckDuckGo", null);
                BrowserDb.get().addFavourite(profile, "https://en.m.wikipedia.org/", "Wikipedia", null);
                BrowserDb.get().addFavourite(profile, "https://github.com/", "GitHub", null);
            }
        }
    }

    void reload(boolean incognito) {
        this.incognito = incognito;
        content.removeAllViews();
        int bg = incognito ? 0xff1c1b22 : Theme.getColor(Theme.key_windowBackgroundWhite);
        int fg = incognito ? 0xffeeeeee : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        int sub = incognito ? 0xffaaaaaa : Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        setBackgroundColor(bg);

        TextView title = new TextView(getContext());
        title.setText(incognito ? "Incognito tab" : "Conuse");
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 28);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(fg);
        title.setGravity(Gravity.CENTER);
        content.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        if (incognito) {
            TextView info = new TextView(getContext());
            info.setText("Pages you open here are not saved in history. Cookies, site data and form entries are deleted when you close all incognito tabs. Downloads and bookmarks you make are kept.");
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            info.setTextColor(sub);
            info.setGravity(Gravity.CENTER);
            content.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 8, 12, 8, 0));
        }

        TextView search = new TextView(getContext());
        search.setText(incognito ? "Search privately" : "Search with " + BrowserStore.searchEngine().title + " or type address");
        search.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        search.setTextColor(sub);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setSingleLine(true);
        search.setEllipsize(TextUtils.TruncateAt.END);
        search.setPadding(dp(18), 0, dp(18), 0);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(24));
        pill.setColor(incognito ? 0xff42414d : Theme.getColor(Theme.key_windowBackgroundGray));
        search.setBackground(pill);
        search.setOnClickListener(v -> host.search());
        content.addView(search, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 24, 0, 24));

        if (incognito) {
            return;
        }
        String profile = Profiles.current();
        seedDefaults(profile);
        List<BrowserDb.Page> favs = BrowserDb.get().favourites(profile);
        TextView header = new TextView(getContext());
        header.setText("Favourites");
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        content.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 0, 0, 8));
        LinearLayout row = null;
        int count = favs.size() + 1;
        for (int i = 0; i < count; i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(getContext());
                content.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 12));
            }
            row.addView(i < favs.size() ? tile(favs, i, fg) : addTile(fg), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        }
        if (row != null) {
            for (int j = count % COLUMNS; j != 0 && j < COLUMNS; j++) {
                row.addView(new FrameLayout(getContext()), LayoutHelper.createLinear(0, 1, 1f));
            }
        }
    }

    private LinearLayout tileBox(String label, int fg) {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, dp(6), 0, dp(6));
        box.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        ImageView icon = new ImageView(getContext());
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(icon, LayoutHelper.createLinear(44, 44));
        TextView name = new TextView(getContext());
        name.setText(label);
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        name.setTextColor(fg);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        box.addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 6, 4, 0));
        return box;
    }

    private LinearLayout tile(List<BrowserDb.Page> favs, int index, int fg) {
        BrowserDb.Page p = favs.get(index);
        LinearLayout box = tileBox(p.label(), fg);
        ImageView icon = (ImageView) box.getChildAt(0);
        icon.setImageBitmap(SiteIcons.letter(p.url, p.title, 44));
        SiteIcons.load(p.url, b -> {
            if (b != null) {
                icon.setImageBitmap(b);
            }
        });
        box.setOnClickListener(v -> host.open(p.url));
        box.setOnLongClickListener(v -> {
            edit(favs, index);
            return true;
        });
        return box;
    }

    private LinearLayout addTile(int fg) {
        LinearLayout box = tileBox("Add", fg);
        ImageView icon = (ImageView) box.getChildAt(0);
        icon.setImageResource(R.drawable.msg_add);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setColorFilter(new PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN));
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
        icon.setBackground(circle);
        box.setOnClickListener(v -> editDialog(null));
        return box;
    }

    private void edit(List<BrowserDb.Page> favs, int index) {
        BrowserDb.Page p = favs.get(index);
        List<CharSequence> items = new ArrayList<>();
        items.add("Edit");
        items.add("Remove");
        if (index > 0) items.add("Move left");
        if (index < favs.size() - 1) items.add("Move right");
        new AlertDialog.Builder(getContext())
                .setTitle(p.label())
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    String choice = items.get(which).toString();
                    if (choice.equals("Edit")) {
                        editDialog(p);
                    } else if (choice.equals("Remove")) {
                        BrowserDb.get().deleteFavourite(p.id);
                        reload(incognito);
                    } else {
                        List<Long> ids = new ArrayList<>();
                        for (BrowserDb.Page f : favs) ids.add(f.id);
                        int to = choice.equals("Move left") ? index - 1 : index + 1;
                        Long moved = ids.remove(index);
                        ids.add(to, moved);
                        BrowserDb.get().orderFavourites(ids);
                        reload(incognito);
                    }
                })
                .show();
    }

    /** Add (p == null) or edit a favourite. */
    void editDialog(BrowserDb.Page p) {
        Context c = getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(4), dp(22), 0);
        EditText name = new EditText(c);
        name.setHint("Name");
        name.setText(p == null ? "" : p.title);
        name.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        EditText url = new EditText(c);
        url.setHint("Address (example.com)");
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(p == null ? "" : p.url);
        url.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        box.addView(name);
        box.addView(url);
        new AlertDialog.Builder(c)
                .setTitle(p == null ? "Add favourite" : "Edit favourite")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String u = url.getText().toString().trim();
                    if (u.isEmpty()) return;
                    String resolved = BrowserStore.resolve(u);
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) n = com.conuse.browser.core.UrlInput.host(resolved);
                    if (p == null) {
                        BrowserDb.get().addFavourite(Profiles.current(), resolved, n, null);
                    } else {
                        BrowserDb.get().updateFavourite(p.id, resolved, n);
                    }
                    reload(incognito);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** "Add to favourites" from the menu for the current page. */
    static void addCurrent(Context c, String url, String title) {
        BrowserDb.get().addFavourite(Profiles.current(), url, title, null);
        android.widget.Toast.makeText(c, "Added to favourites", android.widget.Toast.LENGTH_SHORT).show();
    }
}

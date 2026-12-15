/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.content.Context;
import android.widget.LinearLayout;

import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** A card of check rows ("Select all" + one per item); keeps the picked ids. */
final class ChatChecklist {

    static final class Item {
        final long id;
        final String title;
        final String subtitle;

        Item(long id, String title, String subtitle) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    final LinkedHashSet<Long> selected = new LinkedHashSet<>();
    private final List<TextCheckCell> cells = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();

    void build(Context context, LinearLayout card, List<Item> list, String emptyText) {
        card.removeAllViews();
        cells.clear();
        items.clear();
        items.addAll(list);
        if (list.isEmpty()) {
            card.addView(Ui.small(context, emptyText, Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
            return;
        }
        TextCheckCell all = Ui.check(context, context.getString(R.string.conuse_ch_select_all), null, false, true, on -> {
            selected.clear();
            for (int i = 0; i < items.size(); i++) {
                cells.get(i).setChecked(on);
                if (on) {
                    selected.add(items.get(i).id);
                }
            }
        });
        card.addView(all);
        for (int i = 0; i < list.size(); i++) {
            Item it = list.get(i);
            TextCheckCell cell = Ui.check(context, it.title, it.subtitle, selected.contains(it.id), i < list.size() - 1, on -> {
                if (on) {
                    selected.add(it.id);
                } else {
                    selected.remove(it.id);
                }
            });
            cells.add(cell);
            card.addView(cell);
        }
    }

    long[] ids() {
        long[] out = new long[selected.size()];
        int i = 0;
        for (long id : selected) {
            out[i++] = id;
        }
        return out;
    }
}

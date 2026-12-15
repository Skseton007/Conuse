/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.database.Cursor;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmDb;
import com.conuse.crm.CrmUi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Recipients of a bulk message. Before scheduling: remove people from the list. For a scheduled
 * campaign: see who got it / who is still waiting, remove anyone still waiting, pause or cancel.
 */
public class RecipientsActivity extends BaseFragment {

    public interface Removed {
        void done(Set<String> removedKeys);
    }

    private static final class Row {
        int acc;
        long uid;
        String name = "";
        int status = -1; // -1 = not scheduled yet
        String err = "";
        boolean replied;
    }

    private final List<long[]> keys;
    private final Removed removedCb;
    private final long campId;
    private final Set<String> removed = new HashSet<>();
    private final List<Row> rows = new ArrayList<>();
    private RecyclerListView list;
    private boolean loading, end;

    public RecipientsActivity(List<long[]> keys, Removed cb) {
        this.keys = keys;
        this.removedCb = cb;
        this.campId = 0;
    }

    public RecipientsActivity(long campId) {
        this.keys = null;
        this.removedCb = null;
        this.campId = campId;
    }

    @Override
    public View createView(Context c) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(campId > 0 ? "Campaign" : "Recipients");
        actionBar.setBackgroundColor(CrmStyle.bg());
        actionBar.setItemsColor(CrmStyle.text(), false);
        actionBar.setTitleColor(CrmStyle.text());
        actionBar.setCastShadows(false);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == 1) {
                    campaignMenu();
                }
            }
        });
        if (campId > 0) {
            actionBar.createMenu().addItem(1, R.drawable.ic_ab_other);
        }
        FrameLayout root = new FrameLayout(c);
        root.setBackgroundColor(CrmStyle.bg());
        list = new RecyclerListView(c);
        list.setLayoutManager(new LinearLayoutManager(c));
        list.setAdapter(new RecyclerListView.SelectionAdapter() {
            @Override
            public boolean isEnabled(RecyclerView.ViewHolder holder) {
                return false;
            }

            @Override
            public int getItemCount() {
                return rows.size();
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                LinearLayout r = new LinearLayout(parent.getContext());
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setMinimumHeight(dp(56));
                r.setPadding(dp(18), dp(6), dp(10), dp(6));
                r.setBackgroundColor(CrmStyle.card());
                LinearLayout col = new LinearLayout(parent.getContext());
                col.setOrientation(LinearLayout.VERTICAL);
                col.addView(CrmStyle.label(parent.getContext(), "", 16, CrmStyle.text(), false));
                col.addView(CrmStyle.label(parent.getContext(), "", 13, CrmStyle.text2(), false));
                r.addView(col, LayoutHelper.createLinear(0, -2, 1f));
                TextView x = CrmStyle.softButton(parent.getContext(), "Remove", CrmStyle.RED, () -> {
                });
                r.addView(x, LayoutHelper.createLinear(-2, 36));
                r.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                return new RecyclerListView.Holder(r);
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                Row row = rows.get(position);
                LinearLayout r = (LinearLayout) holder.itemView;
                LinearLayout col = (LinearLayout) r.getChildAt(0);
                ((TextView) col.getChildAt(0)).setText(row.name);
                TextView sub = (TextView) col.getChildAt(1);
                String key = row.acc + ":" + row.uid;
                boolean gone = removed.contains(key);
                sub.setText(gone ? "Removed — will not get it" : statusText(row));
                sub.setTextColor(gone ? CrmStyle.RED : CrmStyle.text2());
                TextView x = (TextView) r.getChildAt(1);
                boolean canRemove = !gone && (row.status == -1 || row.status == CrmDb.S_QUEUED);
                x.setVisibility(canRemove ? View.VISIBLE : View.INVISIBLE);
                x.setOnClickListener(v -> remove(row));
            }
        });
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                if (lm != null && lm.findLastVisibleItemPosition() > rows.size() - 15) {
                    more();
                }
            }
        });
        root.addView(list, LayoutHelper.createFrame(-1, -1));
        fragmentView = root;
        more();
        return fragmentView;
    }

    private static String statusText(Row r) {
        switch (r.status) {
            case CrmDb.S_QUEUED:
                return "Waiting to be sent";
            case CrmDb.S_SENT:
                return r.replied ? "Sent · replied ✓" : "Sent";
            case CrmDb.S_SKIPPED:
                return "Not sent" + (r.err == null || r.err.isEmpty() ? "" : " (" + r.err + ")");
            case CrmDb.S_FAILED:
                return "Failed" + (r.err == null || r.err.isEmpty() ? "" : " (" + r.err + ")");
            default:
                return "Will get the message";
        }
    }

    private void more() {
        if (loading || end) {
            return;
        }
        loading = true;
        int offset = rows.size();
        Crm.IO.execute(() -> {
            List<Row> page = new ArrayList<>();
            CrmDb db = CrmDb.get();
            if (campId > 0) {
                try (Cursor cur = db.getReadableDatabase().rawQuery("SELECT o.acc, o.uid, IFNULL(p.name,''), o.status, IFNULL(o.err,''), o.replied FROM outbox o"
                        + " LEFT JOIN person p ON p.acc=o.acc AND p.uid=o.uid WHERE o.camp=? ORDER BY o.status, o.id LIMIT 60 OFFSET " + offset,
                        CrmDb.args(campId))) {
                    while (cur.moveToNext()) {
                        Row r = new Row();
                        r.acc = cur.getInt(0);
                        r.uid = cur.getLong(1);
                        r.name = cur.getString(2);
                        r.status = cur.getInt(3);
                        r.err = cur.getString(4);
                        r.replied = cur.getInt(5) == 1;
                        page.add(r);
                    }
                }
            } else {
                for (int i = offset; i < Math.min(keys.size(), offset + 60); i++) {
                    long[] k = keys.get(i);
                    CrmDb.Person p = db.person((int) k[0], k[1]);
                    Row r = new Row();
                    r.acc = (int) k[0];
                    r.uid = k[1];
                    r.name = p == null ? String.valueOf(k[1]) : p.name;
                    page.add(r);
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                loading = false;
                if (page.size() < 60) {
                    end = true;
                }
                int s = rows.size();
                rows.addAll(page);
                if (list.getAdapter() != null) {
                    list.getAdapter().notifyItemRangeInserted(s, page.size());
                }
            });
        });
    }

    private void remove(Row row) {
        removed.add(row.acc + ":" + row.uid);
        if (campId > 0) {
            Crm.IO.execute(() -> {
                CrmDb.get().removeFromCamp(campId, row.acc, row.uid);
                CrmUi.changed();
            });
        }
        if (list.getAdapter() != null) {
            list.getAdapter().notifyDataSetChanged();
        }
    }

    private void campaignMenu() {
        CrmDialogs.choose(this, "Campaign", new CharSequence[]{"Pause", "Resume", "Cancel the rest"}, i -> Crm.IO.execute(() -> {
            CrmDb.get().setCampStatus(campId, i == 0 ? CrmDb.C_PAUSED : i == 1 ? CrmDb.C_ACTIVE : CrmDb.C_CANCELLED);
            com.conuse.crm.CrmSender.reschedule();
            CrmUi.changed();
            AndroidUtilities.runOnUIThread(() -> {
                rows.clear();
                end = false;
                if (list.getAdapter() != null) {
                    list.getAdapter().notifyDataSetChanged();
                }
                more();
            });
        }));
    }

    @Override
    public void onFragmentDestroy() {
        if (removedCb != null && !removed.isEmpty()) {
            removedCb.done(removed);
        }
        super.onFragmentDestroy();
    }
}

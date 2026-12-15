/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmData;
import com.conuse.crm.CrmDb;
import com.conuse.crm.core.CrmTime;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * People: search, filter chips (lists + tags), sort, a list that loads 60 rows at a time as you
 * scroll (smooth with thousands), long-press to select (or "Select all"), then tag / message /
 * exclude / block the selection.
 */
final class PeoplePage implements CrmActivity.Page {

    private static final String[] LIST_NAMES = {"All", "Reply pending", "Hot leads", "Payment pending", "Old customers", "Cold leads",
            "Complaints", "Waiting", "Purchased", "Follow up", "Said no", "Excluded", "Blocked"};
    private static final int[] LIST_IDS = {CrmDb.L_ALL, CrmDb.L_PENDING, CrmDb.L_HOT, CrmDb.L_PAYPENDING, CrmDb.L_OLD, CrmDb.L_COLD,
            CrmDb.L_COMPLAINTS, CrmDb.L_WAITING, CrmDb.L_PURCHASED, CrmDb.L_FOLLOW_TODAY, CrmDb.L_REFUSED, CrmDb.L_EXCLUDED, CrmDb.L_BLOCKED};
    private static final String[] SORTS = {"Newest message", "Hot-lead score", "Name", "Oldest message"};

    private final CrmActivity f;
    private LinearLayout root;
    private LinearLayout chips;
    private TextView countView;
    private RecyclerListView list;
    private Adapter adapter;
    private LinearLayout selectBar;
    private TextView selectCount;

    private final CrmDb.Filter filter = new CrmDb.Filter();
    private final List<CrmDb.Person> rows = new ArrayList<>();
    private int total;
    private boolean loadingPage, endReached;
    private int generation;

    private boolean selecting;
    private final Set<String> selected = new HashSet<>();

    PeoplePage(CrmActivity f, int startList) {
        this.f = f;
        if (startList >= 0) {
            filter.list = startList;
        }
    }

    void setList(int list) {
        filter.list = list;
        filter.tag = 0;
        if (root != null) {
            buildChips();
        }
    }

    void setTag(long tag) {
        filter.list = CrmDb.L_ALL;
        filter.tag = tag;
        if (root != null) {
            buildChips();
        }
    }

    @Override
    public View view() {
        if (root != null) {
            return root;
        }
        Context c = f.getParentActivity();
        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);

        // search field (iOS style)
        EditText search = new EditText(c);
        search.setHint("Search name, @username, note, course");
        search.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        search.setTextColor(CrmStyle.text());
        search.setHintTextColor(CrmStyle.text2());
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(CrmStyle.round(androidx.core.graphics.ColorUtils.setAlphaComponent(CrmStyle.text2(), 36), 12));
        search.setPadding(dp(14), dp(9), dp(14), dp(9));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                filter.query = s.toString();
                AndroidUtilities.cancelRunOnUIThread(reload);
                AndroidUtilities.runOnUIThread(reload, 250);
            }
        });
        root.addView(search, LayoutHelper.createLinear(-1, 42, 16, 4, 16, 8));

        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(c);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(dp(12), 0, dp(12), 0);
        hs.addView(chips);
        root.addView(hs, LayoutHelper.createLinear(-1, 40, 0, 0, 0, 4));

        LinearLayout info = new LinearLayout(c);
        info.setOrientation(LinearLayout.HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        countView = CrmStyle.label(c, "", 13, CrmStyle.text2(), false);
        info.addView(countView, LayoutHelper.createLinear(0, -2, 1f));
        TextView sort = CrmStyle.label(c, "Sort", 14, CrmStyle.accent(), true);
        sort.setPadding(dp(10), dp(8), dp(10), dp(8));
        sort.setOnClickListener(v -> CrmDialogs.choose(f, "Sort by", SORTS, i -> {
            filter.sort = i;
            reload.run();
        }));
        info.addView(sort);
        TextView sel = CrmStyle.label(c, "Select", 14, CrmStyle.accent(), true);
        sel.setPadding(dp(10), dp(8), dp(10), dp(8));
        sel.setOnClickListener(v -> setSelecting(!selecting));
        info.addView(sel);
        root.addView(info, LayoutHelper.createLinear(-1, -2, 20, 0, 8, 0));

        FrameLayout frame = new FrameLayout(c);
        list = new RecyclerListView(c);
        list.setLayoutManager(new LinearLayoutManager(c));
        list.setVerticalScrollBarEnabled(true);
        list.setClipToPadding(false);
        list.setPadding(0, dp(4), 0, CrmActivity.bottomRoom() + dp(60));
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((view, position) -> {
            if (position >= rows.size()) {
                return;
            }
            CrmDb.Person p = rows.get(position);
            if (selecting) {
                toggle(p);
            } else {
                f.openProfile(p.acc, p.uid);
            }
        });
        list.setOnItemLongClickListener((view, position) -> {
            if (position >= rows.size()) {
                return false;
            }
            if (!selecting) {
                setSelecting(true);
            }
            toggle(rows.get(position));
            return true;
        });
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                if (lm != null && lm.findLastVisibleItemPosition() > rows.size() - 20) {
                    loadMore();
                }
            }
        });
        frame.addView(list, LayoutHelper.createFrame(-1, -1));

        // selection actions, above the tab bar
        selectBar = new LinearLayout(c);
        selectBar.setOrientation(LinearLayout.HORIZONTAL);
        selectBar.setGravity(Gravity.CENTER_VERTICAL);
        selectBar.setPadding(dp(12), dp(8), dp(8), dp(8));
        selectBar.setBackground(CrmStyle.round(CrmStyle.glass(), 16));
        selectBar.setElevation(dp(3));
        selectCount = CrmStyle.label(c, "", 14, CrmStyle.text(), true);
        selectBar.addView(selectCount, LayoutHelper.createLinear(0, -2, 1f));
        selectBar.addView(CrmStyle.softButton(c, "All", 0, this::selectAll), LayoutHelper.createLinear(-2, 40, 0, 0, 6, 0));
        selectBar.addView(CrmStyle.softButton(c, "Actions", 0, this::actions), LayoutHelper.createLinear(-2, 40, 0, 0, 6, 0));
        selectBar.addView(CrmStyle.softButton(c, "✕", CrmStyle.GRAY, () -> setSelecting(false)), LayoutHelper.createLinear(44, 40));
        selectBar.setVisibility(View.GONE);
        frame.addView(selectBar, LayoutHelper.createFrame(-1, -2, Gravity.BOTTOM, 12, 0, 12, 58 + 10));
        root.addView(frame, LayoutHelper.createLinear(-1, 0, 1f));
        buildChips();
        return root;
    }

    private void buildChips() {
        Context c = f.getParentActivity();
        chips.removeAllViews();
        for (int i = 0; i < LIST_IDS.length; i++) {
            final int id = LIST_IDS[i];
            boolean sel = filter.tag == 0 && filter.list == id;
            TextView chip = CrmStyle.chip(c, LIST_NAMES[i], sel, id == CrmDb.L_COMPLAINTS ? CrmStyle.RED : 0);
            chip.setOnClickListener(v -> {
                filter.list = id;
                filter.tag = 0;
                if (id == CrmDb.L_COLD) {
                    askColdDays();
                }
                buildChips();
                reload.run();
            });
            chips.addView(chip, LayoutHelper.createLinear(-2, 34, 4, 3, 4, 3));
        }
        Crm.IO.execute(() -> {
            List<CrmDb.Tag> tags = CrmDb.get().tags(false);
            AndroidUtilities.runOnUIThread(() -> {
                for (CrmDb.Tag t : tags) {
                    boolean sel = filter.tag == t.id;
                    TextView chip = CrmStyle.chip(c, "# " + t.name, sel, t.color);
                    chip.setOnClickListener(v -> {
                        filter.tag = sel ? 0 : t.id;
                        filter.list = CrmDb.L_ALL;
                        buildChips();
                        reload.run();
                    });
                    chips.addView(chip, LayoutHelper.createLinear(-2, 34, 4, 3, 4, 3));
                }
                TextView date = CrmStyle.chip(c, filter.from > 0 || filter.to > 0 ? "📅 " + dateLabel() : "📅 Date", filter.from > 0, 0);
                date.setOnClickListener(v -> askDates());
                chips.addView(date, LayoutHelper.createLinear(-2, 34, 4, 3, 4, 3));
            });
        });
    }

    private String dateLabel() {
        if (filter.from <= 0) {
            return "Date";
        }
        return android.text.format.DateFormat.format("d MMM", filter.from) + (filter.to > 0 ? "–" + android.text.format.DateFormat.format("d MMM", filter.to - 1) : "+");
    }

    private void askColdDays() {
        CrmDialogs.choose(f, "Quiet for at least", new CharSequence[]{"1 month", "2 months", "3 months", "6 months", "1 year"}, i -> {
            int[] d = {30, 60, 90, 180, 365};
            filter.coldDays = d[i];
            reload.run();
        });
    }

    private void askDates() {
        CharSequence[] items = {"Today", "Yesterday", "Last 7 days", "This month", "Last 30 days", "Older than 30 days", "Any date"};
        CrmDialogs.choose(f, "Last message", items, i -> {
            long now = System.currentTimeMillis();
            long day = CrmTime.startOfDay(now);
            switch (i) {
                case 0:
                    filter.from = day;
                    filter.to = 0;
                    break;
                case 1:
                    filter.from = CrmTime.addDays(now, -1, null);
                    filter.to = day;
                    break;
                case 2:
                    filter.from = CrmTime.addDays(now, -6, null);
                    filter.to = 0;
                    break;
                case 3:
                    filter.from = CrmTime.startOfMonth(now, null);
                    filter.to = 0;
                    break;
                case 4:
                    filter.from = CrmTime.addDays(now, -29, null);
                    filter.to = 0;
                    break;
                case 5:
                    filter.from = 1;
                    filter.to = CrmTime.addDays(now, -30, null);
                    break;
                default:
                    filter.from = 0;
                    filter.to = 0;
                    break;
            }
            buildChips();
            reload.run();
        });
    }

    private final Runnable reload = () -> {
        generation++;
        rows.clear();
        endReached = false;
        loadingPage = false;
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        loadMore();
        countTotal();
    };

    @Override
    public void refresh() {
        // keep what is on screen; reload the visible pages in place
        if (list == null) {
            return;
        }
        int keep = Math.max(CrmDb.PAGE, rows.size());
        int gen = ++generation;
        CrmDb.Filter fl = filter.copy();
        fl.accounts = Crm.listSlots();
        Crm.IO.execute(() -> {
            List<CrmDb.Person> all = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (int off = 0; off < keep; off += CrmDb.PAGE) {
                List<CrmDb.Person> p = CrmDb.get().page(fl, off, now);
                all.addAll(p);
                if (p.size() < CrmDb.PAGE) {
                    break;
                }
            }
            int count = CrmDb.get().count(fl, now);
            AndroidUtilities.runOnUIThread(() -> {
                if (gen != generation) {
                    return;
                }
                rows.clear();
                rows.addAll(all);
                total = count;
                endReached = rows.size() >= total;
                loadingPage = false;
                adapter.notifyDataSetChanged();
                updateCount();
            });
        });
    }

    private void countTotal() {
        int gen = generation;
        CrmDb.Filter fl = filter.copy();
        fl.accounts = Crm.listSlots();
        Crm.IO.execute(() -> {
            int n = CrmDb.get().count(fl, System.currentTimeMillis());
            AndroidUtilities.runOnUIThread(() -> {
                if (gen == generation) {
                    total = n;
                    updateCount();
                }
            });
        });
    }

    private void updateCount() {
        countView.setText(total == 1 ? "1 person" : String.format(java.util.Locale.US, "%,d people", total));
        if (selecting) {
            selectCount.setText(selected.size() + " selected");
        }
    }

    private void loadMore() {
        if (loadingPage || endReached) {
            return;
        }
        loadingPage = true;
        int gen = generation;
        int offset = rows.size();
        CrmDb.Filter fl = filter.copy();
        fl.accounts = Crm.listSlots();
        Crm.IO.execute(() -> {
            List<CrmDb.Person> page = CrmDb.get().page(fl, offset, System.currentTimeMillis());
            AndroidUtilities.runOnUIThread(() -> {
                if (gen != generation) {
                    return;
                }
                loadingPage = false;
                int start = rows.size();
                rows.addAll(page);
                if (page.size() < CrmDb.PAGE) {
                    endReached = true;
                }
                adapter.notifyItemRangeInserted(start, page.size());
            });
        });
    }

    // ------------------------------------------------------------------ selection

    private void setSelecting(boolean on) {
        selecting = on;
        selected.clear();
        selectBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            selectBar.setTranslationY(dp(40));
            selectBar.setAlpha(0);
            selectBar.animate().translationY(0).alpha(1).setDuration(180).start();
        }
        adapter.notifyDataSetChanged();
        updateCount();
    }

    private void toggle(CrmDb.Person p) {
        if (!selected.remove(p.key())) {
            selected.add(p.key());
        }
        adapter.notifyDataSetChanged();
        updateCount();
    }

    /** Selects everyone in the current filter (not only the loaded rows). */
    private void selectAll() {
        CrmDb.Filter fl = filter.copy();
        fl.accounts = Crm.listSlots();
        Crm.IO.execute(() -> {
            List<long[]> keys = CrmDb.get().keys(fl, System.currentTimeMillis());
            AndroidUtilities.runOnUIThread(() -> {
                if (selected.size() >= keys.size()) {
                    selected.clear();
                } else {
                    for (long[] k : keys) {
                        selected.add(k[0] + ":" + k[1]);
                    }
                }
                adapter.notifyDataSetChanged();
                updateCount();
            });
        });
    }

    private List<long[]> selection() {
        List<long[]> out = new ArrayList<>();
        for (String k : selected) {
            String[] p = k.split(":");
            out.add(new long[]{Long.parseLong(p[0]), Long.parseLong(p[1])});
        }
        return out;
    }

    private void actions() {
        if (selected.isEmpty()) {
            return;
        }
        List<long[]> sel = selection();
        CharSequence[] items = {"Send a message…", "Add a tag…", "Remove a tag…", "Exclude from reminders", "Allow reminders again",
                "Block (spam)", "Unblock"};
        CrmDialogs.choose(f, sel.size() + " selected", items, i -> {
            switch (i) {
                case 0:
                    f.presentFragment(new ComposeActivity(sel, null));
                    setSelecting(false);
                    break;
                case 1:
                case 2:
                    pickTag(sel, i == 1);
                    break;
                default:
                    int flag = i <= 4 ? CrmDb.F_EXCLUDED : CrmDb.F_BLOCKED;
                    boolean on = i == 3 || i == 5;
                    Crm.IO.execute(() -> {
                        for (long[] k : sel) {
                            CrmData.setFlag((int) k[0], k[1], flag, on);
                        }
                    });
                    setSelecting(false);
                    break;
            }
        });
    }

    private void pickTag(List<long[]> sel, boolean add) {
        Crm.IO.execute(() -> {
            List<CrmDb.Tag> tags = CrmDb.get().tags(false);
            AndroidUtilities.runOnUIThread(() -> {
                CharSequence[] names = new CharSequence[tags.size()];
                for (int i = 0; i < names.length; i++) {
                    names[i] = tags.get(i).name;
                }
                CrmDialogs.choose(f, add ? "Add tag" : "Remove tag", names, i -> {
                    CrmDb.Tag t = tags.get(i);
                    if (add && t.id == CrmDb.TAG_PURCHASED) {
                        CrmDialogs.info(f, "Purchased", "Mark purchases one by one from each person's card, so the course and amount are saved.");
                        return;
                    }
                    Crm.IO.execute(() -> {
                        for (long[] k : sel) {
                            CrmData.setTag((int) k[0], k[1], t.id, add);
                        }
                    });
                    setSelecting(false);
                });
            });
        });
    }

    // ------------------------------------------------------------------ rows

    private final class Adapter extends RecyclerListView.SelectionAdapter {
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            PersonCell cell = new PersonCell(parent.getContext());
            cell.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            CrmDb.Person p = rows.get(position);
            ((PersonCell) holder.itemView).set(p, selecting, selected.contains(p.key()), position < rows.size() - 1);
        }
    }

    /** One person: avatar, name + status badges, last message, time / waiting, hot score. 72dp. */
    static final class PersonCell extends LinearLayout {
        private final BackupImageView avatar;
        private final AvatarDrawable avatarDrawable = new AvatarDrawable();
        private final TextView name, sub, right;
        private final LinearLayout badges;
        private final View check;
        private boolean divider, isChecked;
        private final Paint linePaint = new Paint();

        PersonCell(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(16), 0, dp(14), 0);
            setMinimumHeight(dp(72));
            setWillNotDraw(false);
            setBackgroundColor(CrmStyle.card());
            check = new View(c) {
                private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

                @Override
                protected void onDraw(Canvas canvas) {
                    float r = getWidth() / 2f - dp(1);
                    if (isChecked) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(CrmStyle.accent());
                        canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, r, p);
                        p.setColor(0xFFFFFFFF);
                        p.setStrokeWidth(dp(2));
                        p.setStyle(Paint.Style.STROKE);
                        float cx = getWidth() / 2f, cy = getHeight() / 2f;
                        canvas.drawLine(cx - dp(5), cy, cx - dp(1), cy + dp(4), p);
                        canvas.drawLine(cx - dp(1), cy + dp(4), cx + dp(6), cy - dp(4), p);
                    } else {
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(dp(1.5f));
                        p.setColor(CrmStyle.text2());
                        canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, r, p);
                    }
                }
            };
            addView(check, LayoutHelper.createLinear(24, 24, 0, 0, 12, 0));
            avatar = new BackupImageView(c);
            avatar.setRoundRadius(dp(24));
            addView(avatar, LayoutHelper.createLinear(48, 48, 0, 0, 12, 0));
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            LinearLayout top = new LinearLayout(c);
            top.setOrientation(HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            name = CrmStyle.label(c, "", 16, CrmStyle.text(), true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(name, LayoutHelper.createLinear(-2, -2, 0f, Gravity.CENTER_VERTICAL));
            badges = new LinearLayout(c);
            badges.setOrientation(HORIZONTAL);
            top.addView(badges, LayoutHelper.createLinear(-2, -2, 6, 0, 0, 0));
            col.addView(top);
            sub = CrmStyle.label(c, "", 14, CrmStyle.text2(), false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sub, LayoutHelper.createLinear(-1, -2, 0, 2, 0, 0));
            addView(col, LayoutHelper.createLinear(0, -2, 1f));
            right = CrmStyle.label(c, "", 12.5f, CrmStyle.text2(), false);
            right.setGravity(Gravity.END);
            addView(right, LayoutHelper.createLinear(-2, -2, 8, 0, 0, 0));
            linePaint.setColor(CrmStyle.divider());
        }

        void set(CrmDb.Person p, boolean selecting, boolean checked, boolean divider) {
            this.divider = divider;
            isChecked = checked;
            check.setVisibility(selecting ? VISIBLE : GONE);
            check.invalidate();
            name.setText(p.name.isEmpty() ? String.valueOf(p.uid) : p.name);
            String last = p.lastText == null ? "" : p.lastText.replace('\n', ' ');
            sub.setText((p.lastDir == 2 ? "You: " : "") + last);
            String when = TodayPage.ago(p.lastTs);
            if (p.waiting() && !p.has(CrmDb.F_BLOCKED)) {
                when = "⏳ " + TodayPage.waited(p.lastIn);
            }
            right.setText(when + (p.score >= 30 ? "\n🔥 " + p.score : ""));
            right.setTextColor(p.waiting() ? CrmStyle.ORANGE : CrmStyle.text2());
            badges.removeAllViews();
            Context c = getContext();
            if (p.has(CrmDb.F_COMPLAINT)) {
                badges.addView(CrmStyle.badge(c, "Complaint", CrmStyle.RED), LayoutHelper.createLinear(-2, -2, 0, 0, 4, 0));
            }
            if (p.has(CrmDb.F_PURCHASED)) {
                badges.addView(CrmStyle.badge(c, "Purchased", CrmStyle.PURPLE), LayoutHelper.createLinear(-2, -2, 0, 0, 4, 0));
            } else if (p.has(CrmDb.F_PAYPENDING)) {
                badges.addView(CrmStyle.badge(c, "Pay pending", CrmStyle.TEAL), LayoutHelper.createLinear(-2, -2, 0, 0, 4, 0));
            }
            if (p.has(CrmDb.F_REFUSED)) {
                badges.addView(CrmStyle.badge(c, "Said no", CrmStyle.ORANGE), LayoutHelper.createLinear(-2, -2, 0, 0, 4, 0));
            }
            if (p.has(CrmDb.F_EXCLUDED)) {
                badges.addView(CrmStyle.badge(c, "No reminders", CrmStyle.GRAY), LayoutHelper.createLinear(-2, -2, 0, 0, 4, 0));
            }
            if (p.has(CrmDb.F_PENDING)) {
                badges.addView(CrmStyle.badge(c, "Reply", CrmStyle.BLUE), LayoutHelper.createLinear(-2, -2, 0, 0, 4, 0));
            }
            TLRPC.User u = p.acc >= 0 ? MessagesController.getInstance(p.acc).getUser(p.uid) : null; // fake test people use slot -1
            if (u != null) {
                avatarDrawable.setInfo(p.acc, u);
                avatar.setForUserOrChat(u, avatarDrawable);
            } else {
                avatarDrawable.setInfo(p.uid, p.name, null);
                avatar.setImageDrawable(avatarDrawable);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (divider) {
                canvas.drawRect(dp(76), getHeight() - 1, getWidth(), getHeight(), linePaint);
            }
        }
    }
}

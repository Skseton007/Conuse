/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.accounts;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.PhoneFormat.PhoneFormat;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Collections;

/**
 * Settings → Conuse → Accounts: the user's account order (drag) and default account (star).
 * Debug builds have a test mode that adds fake rows in memory only (nothing is saved).
 */
public class AccountsActivity extends BaseFragment {

    private static final int MENU_TEST_ADD = 1;
    private static final int MENU_TEST_REMOVE = 2;

    /** One list row: a logged-in slot, or a fake test row (slot -1, debug builds only). */
    private static final class Row {
        int slot;
        long userId;
        String name;
        String sub;
        TLRPC.User user;
    }

    private final ArrayList<Row> rows = new ArrayList<>();
    private long fakeDefault; // test mode only
    private RecyclerView list;
    private Adapter adapter;
    private ItemTouchHelper touchHelper;
    private TextView empty;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(context.getString(R.string.conuse_acc_title));
        if (BuildVars.DEBUG_VERSION) {
            org.telegram.ui.ActionBar.ActionBarMenuItem more = actionBar.createMenu().addItem(0, R.drawable.ic_ab_other);
            more.addSubItem(MENU_TEST_ADD, context.getString(R.string.conuse_acc_test_add));
            more.addSubItem(MENU_TEST_REMOVE, context.getString(R.string.conuse_acc_test_remove));
        }
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_TEST_ADD) {
                    addFakeRows();
                } else if (id == MENU_TEST_REMOVE) {
                    removeFakeRows();
                }
            }
        });

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        list = new RecyclerView(context);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        adapter = new Adapter();
        list.setAdapter(adapter);
        touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from, @NonNull RecyclerView.ViewHolder to) {
                int a = from.getAdapterPosition();
                int b = to.getAdapterPosition();
                if (a < 0 || b < 0) {
                    return false;
                }
                Collections.swap(rows, a, b);
                adapter.notifyItemMoved(a, b);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }

            @Override
            public boolean isLongPressDragEnabled() {
                return true;
            }

            @Override
            public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder holder) {
                super.clearView(rv, holder);
                holder.itemView.setBackground(Theme.getSelectorDrawable(false));
                saveOrder();
            }

            @Override
            public void onSelectedChanged(RecyclerView.ViewHolder holder, int actionState) {
                super.onSelectedChanged(holder, actionState);
                if (holder != null && actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    holder.itemView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
                }
            }
        });
        touchHelper.attachToRecyclerView(list);
        root.addView(list, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));

        empty = info(context, context.getString(R.string.conuse_acc_none));
        root.addView(empty);
        root.addView(info(context, context.getString(R.string.conuse_acc_info)));
        root.addView(info(context, context.getString(R.string.conuse_acc_cap, UserConfig.MAX_ACCOUNT_COUNT)));

        reload();
        fragmentView = root;
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (adapter != null && !hasFakeRows()) {
            reload();
        }
    }

    private static TextView info(Context context, String text) {
        TextView info = new TextView(context);
        info.setText(text);
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        info.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText4));
        info.setPadding(dp(21), dp(10), dp(21), dp(2));
        return info;
    }

    private void reload() {
        rows.clear();
        for (int a : AccountOrder.sortedAccounts()) {
            TLRPC.User user = UserConfig.getInstance(a).getCurrentUser();
            if (user == null) continue;
            Row r = new Row();
            r.slot = a;
            r.userId = user.id;
            r.user = user;
            r.name = UserObject.getUserName(user);
            r.sub = user.phone != null && !user.phone.isEmpty() ? PhoneFormat.getInstance().format("+" + user.phone) : "";
            rows.add(r);
        }
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private boolean hasFakeRows() {
        for (Row r : rows) {
            if (r.slot < 0) return true;
        }
        return false;
    }

    private void addFakeRows() {
        if (hasFakeRows()) return;
        for (int i = 1; i <= 12; i++) {
            Row r = new Row();
            r.slot = -1;
            r.userId = -i;
            r.name = "Test account " + i;
            r.sub = "fake slot " + (UserConfig.MAX_ACCOUNT_COUNT - i) + " (not saved)";
            rows.add(r);
        }
        empty.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void removeFakeRows() {
        fakeDefault = 0;
        reload();
    }

    private void saveOrder() {
        if (hasFakeRows()) {
            return; // test mode: order is only shown, never saved
        }
        ArrayList<Integer> slots = new ArrayList<>();
        for (Row r : rows) slots.add(r.slot);
        AccountOrder.setOrder(slots);
    }

    private boolean isDefault(Row r) {
        if (r.slot < 0 || hasFakeRows()) {
            return fakeDefault != 0 && fakeDefault == r.userId;
        }
        return AccountOrder.isDefault(r.slot);
    }

    private void toggleDefault(Row r) {
        boolean on = !isDefault(r);
        if (hasFakeRows()) {
            fakeDefault = on ? r.userId : 0;
        } else {
            AccountOrder.setDefault(on ? r.slot : -1);
        }
        Toast.makeText(getParentActivity(), on
                ? AndroidUtilities.replaceTags(getParentActivity().getString(R.string.conuse_acc_default_set, r.name)).toString()
                : getParentActivity().getString(R.string.conuse_acc_default_off), Toast.LENGTH_SHORT).show();
        adapter.notifyDataSetChanged();
    }

    private final class Holder extends RecyclerView.ViewHolder {
        final BackupImageView avatar;
        final AvatarDrawable avatarDrawable = new AvatarDrawable();
        final TextView name;
        final TextView sub;
        final ImageView star;
        final ImageView handle;

        @SuppressLint("ClickableViewAccessibility")
        Holder(Context context) {
            super(new FrameLayout(context));
            FrameLayout f = (FrameLayout) itemView;
            f.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
            f.setBackground(Theme.getSelectorDrawable(false));

            handle = new ImageView(context);
            handle.setImageResource(R.drawable.list_reorder);
            handle.setScaleType(ImageView.ScaleType.CENTER);
            handle.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_stickers_menu), PorterDuff.Mode.MULTIPLY));
            handle.setContentDescription("Drag to reorder");
            handle.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    touchHelper.startDrag(Holder.this);
                }
                return false;
            });
            f.addView(handle, LayoutHelper.createFrame(48, 64, Gravity.LEFT | Gravity.CENTER_VERTICAL, 4, 0, 0, 0));

            avatar = new BackupImageView(context);
            avatar.setRoundRadius(dp(20));
            f.addView(avatar, LayoutHelper.createFrame(40, 40, Gravity.LEFT | Gravity.CENTER_VERTICAL, 52, 0, 0, 0));

            name = new TextView(context);
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            f.addView(name, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 104, 11, 60, 0));

            sub = new TextView(context);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            sub.setSingleLine(true);
            sub.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            f.addView(sub, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 104, 34, 60, 0));

            star = new ImageView(context);
            star.setScaleType(ImageView.ScaleType.CENTER);
            star.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
            f.addView(star, LayoutHelper.createFrame(48, 48, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 8, 0));
        }

        void bind(Row r) {
            name.setText(r.name);
            sub.setText(r.sub);
            if (r.user != null) {
                avatarDrawable.setInfo(r.slot, r.user);
                avatar.setForUserOrChat(r.user, avatarDrawable);
            } else {
                avatarDrawable.setInfo(r.userId, r.name, null);
                avatar.setImageDrawable(avatarDrawable);
            }
            boolean def = isDefault(r);
            star.setImageResource(R.drawable.msg_fave);
            star.setColorFilter(new PorterDuffColorFilter(def ? 0xFFF5B400 : Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
            star.setContentDescription(def ? "Default account" : "Make default");
            star.setOnClickListener(v -> toggleDefault(r));
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(parent.getContext());
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            holder.bind(rows.get(position));
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }
}

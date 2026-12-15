/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.conuse.crm.Crm;
import com.conuse.crm.CrmScan;
import com.conuse.crm.CrmUi;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.LayoutHelper;

/**
 * The CRM panel: four tabs at the bottom (one-handed): Today, People, Send, Settings. The tab bar
 * is translucent over the content. Data comes from the CRM thread; the screen only shows a page.
 */
public class CrmActivity extends BaseFragment implements CrmUi.Listener {

    public static final int TAB_TODAY = 0, TAB_PEOPLE = 1, TAB_SEND = 2, TAB_SETTINGS = 3;
    private static final String[] TITLES = {"Today", "People", "Send", "Settings"};
    private static final int[] ICONS = {R.drawable.msg_stats, R.drawable.msg_contacts, R.drawable.msg_send, R.drawable.msg_settings};

    interface Page {
        View view();

        void refresh();
    }

    private final Page[] pages = new Page[4];
    private FrameLayout container;
    private final LinearLayout[] tabViews = new LinearLayout[4];
    private int tab;
    private int startList = -1;

    public CrmActivity() {
        this(Crm.enabled() ? TAB_TODAY : TAB_SETTINGS);
    }

    public CrmActivity(int startTab) {
        tab = startTab;
    }

    /** Opens the People tab on one list (e.g. "Reply pending"). */
    public static CrmActivity forList(int list) {
        CrmActivity a = new CrmActivity(TAB_PEOPLE);
        a.startList = list;
        return a;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setBackgroundColor(CrmStyle.bg());
        actionBar.setItemsColor(CrmStyle.text(), false);
        actionBar.setItemsBackgroundColor(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_listSelector), false);
        actionBar.setTitleColor(CrmStyle.text());
        actionBar.setCastShadows(false);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(CrmStyle.bg());
        container = new FrameLayout(context);
        root.addView(container, LayoutHelper.createFrame(-1, -1));

        // frosted tab bar
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(CrmStyle.glass());
        bar.setElevation(dp(0.5f));
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout t = new LinearLayout(context);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            ImageView iv = new ImageView(context);
            iv.setImageResource(ICONS[i]);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            t.addView(iv, LayoutHelper.createLinear(26, 26));
            TextView tv = CrmStyle.label(context, TITLES[i], 11, CrmStyle.text2(), false);
            tv.setGravity(Gravity.CENTER);
            t.addView(tv, LayoutHelper.createLinear(-2, -2, 0, 2, 0, 0));
            t.setBackground(org.telegram.ui.ActionBar.Theme.createSelectorDrawable(org.telegram.ui.ActionBar.Theme.getColor(
                    org.telegram.ui.ActionBar.Theme.key_listSelector), org.telegram.ui.ActionBar.Theme.RIPPLE_MASK_CIRCLE_20DP));
            t.setOnClickListener(v -> select(idx));
            t.setContentDescription(TITLES[i]);
            tabViews[i] = t;
            bar.addView(t, LayoutHelper.createLinear(0, -1, 1f));
        }
        View line = new View(context);
        line.setBackgroundColor(CrmStyle.divider());
        root.addView(bar, LayoutHelper.createFrame(-1, 58, Gravity.BOTTOM));
        root.addView(line, LayoutHelper.createFrame(-1, 0.5f, Gravity.BOTTOM, 0, 0, 0, 58));
        fragmentView = root;
        select(tab);
        return fragmentView;
    }

    private Page page(int i) {
        if (pages[i] == null) {
            switch (i) {
                case TAB_TODAY:
                    pages[i] = new TodayPage(this);
                    break;
                case TAB_PEOPLE:
                    pages[i] = new PeoplePage(this, startList);
                    break;
                case TAB_SEND:
                    pages[i] = new SendPage(this);
                    break;
                default:
                    pages[i] = new SettingsPage(this);
                    break;
            }
        }
        return pages[i];
    }

    public void select(int i) {
        tab = i;
        container.removeAllViews();
        Page p = page(i);
        View v = p.view();
        if (v.getParent() != null) {
            ((android.view.ViewGroup) v.getParent()).removeView(v);
        }
        container.addView(v, LayoutHelper.createFrame(-1, -1));
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(160).start();
        actionBar.setTitle(i == TAB_TODAY ? "CRM" : TITLES[i]);
        for (int k = 0; k < 4; k++) {
            int color = k == i ? CrmStyle.accent() : CrmStyle.text2();
            ((ImageView) tabViews[k].getChildAt(0)).setColorFilter(color);
            ((TextView) tabViews[k].getChildAt(1)).setTextColor(color);
        }
        p.refresh();
    }

    public void showPeople(int list) {
        PeoplePage pp = (PeoplePage) page(TAB_PEOPLE);
        pp.setList(list);
        select(TAB_PEOPLE);
    }

    public void showPeopleTag(long tagId) {
        PeoplePage pp = (PeoplePage) page(TAB_PEOPLE);
        pp.setTag(tagId);
        select(TAB_PEOPLE);
    }

    public void openProfile(int account, long uid) {
        presentFragment(new CrmProfileActivity(account, uid));
    }

    public void openChat(int account, long uid) {
        if (account != currentAccount) {
            org.telegram.ui.Components.BulletinFactory.of(this).createSimpleBulletin(R.raw.error,
                    "This chat belongs to another account — switch account first").show();
            return;
        }
        Bundle args = new Bundle();
        args.putLong("user_id", uid);
        presentFragment(new ChatActivity(args));
    }

    @Override
    public void onResume() {
        super.onResume();
        CrmUi.add(this);
        CrmScan.resume();
        com.conuse.crm.CrmAi.onCrmOpened();
        if (fragmentView != null && pages[tab] != null) {
            pages[tab].refresh();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        CrmUi.remove(this);
    }

    @Override
    public void onFragmentDestroy() {
        CrmUi.remove(this);
        super.onFragmentDestroy();
    }

    @Override
    public void onCrmChanged() {
        if (fragmentView != null && pages[tab] != null) {
            pages[tab].refresh();
        }
    }

    /** 58dp bar: pages leave this much room at the bottom. */
    static int bottomRoom() {
        return dp(58 + 12);
    }
}

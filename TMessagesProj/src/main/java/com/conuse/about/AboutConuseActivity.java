/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.about;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/**
 * "About Conuse": states that this is an unofficial client that uses the Telegram API.
 *
 * Text is read straight from Android resources (not LocaleController), so the branding filter
 * does not rewrite the word "Telegram" here, where it must name Telegram.
 */
public class AboutConuseActivity extends BaseFragment {

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(context.getString(R.string.conuse_about_title));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        ScrollView scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(24), dp(24), dp(24));
        scrollView.addView(layout, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.logo_middle);
        layout.addView(logo, LayoutHelper.createLinear(72, 72, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 12));

        TextView name = new TextView(context);
        // Conuse version (gradle.properties CONUSE_VERSION_NAME) + the Telegram version it is built on
        name.setText(context.getString(R.string.conuse_about_name_version, org.telegram.messenger.BuildConfig.CONUSE_VERSION_NAME)
                + "  ·  Telegram " + BuildVars.BUILD_VERSION_STRING);
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        name.setTypeface(AndroidUtilities.bold());
        name.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        name.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 20));

        addParagraph(context, layout, R.string.conuse_about_unofficial, true);
        addParagraph(context, layout, R.string.conuse_about_unofficial_hinglish, false);
        addParagraph(context, layout, R.string.conuse_about_license, false);
        addParagraph(context, layout, R.string.conuse_about_privacy, false);
        addParagraph(context, layout, R.string.conuse_about_downloads, false);

        fragmentView = scrollView;
        return fragmentView;
    }

    private void addParagraph(Context context, LinearLayout layout, int res, boolean emphasis) {
        TextView text = new TextView(context);
        text.setText(AndroidUtilities.replaceTags(context.getString(res)));
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        text.setLineSpacing(dp(2), 1f);
        text.setTextColor(Theme.getColor(emphasis ? Theme.key_windowBackgroundWhiteBlackText : Theme.key_windowBackgroundWhiteGrayText));
        text.setLinkTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteLinkText));
        text.setMovementMethod(LinkMovementMethod.getInstance());
        layout.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 16));
    }
}

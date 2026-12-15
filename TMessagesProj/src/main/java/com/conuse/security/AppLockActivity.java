/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.security;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import androidx.biometric.BiometricManager;

import com.conuse.ui.Ui;

import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.PasscodeActivity;

/**
 * App lock, off by default. Built on Telegram's own passcode lock: turning it on asks for an app
 * passcode (the fallback, so you can never be locked out) and switches on fingerprint unlock, which
 * uses the Android biometric prompt with strong (fingerprint-class) biometrics only — no face unlock
 * needed.
 */
public class AppLockActivity extends BaseFragment {

    private LinearLayout card;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_lock_title));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];
        content.addView(Ui.info(context, context.getString(R.string.conuse_lock_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_lock_info_hinglish)));
        card = Ui.card(context, content);
        build(context);
        return fragmentView;
    }

    private boolean fingerprintAvailable(Context c) {
        try {
            return BiometricManager.from(c).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Throwable t) {
            return false;
        }
    }

    private void build(Context context) {
        card.removeAllViews();
        card.addView(Ui.header(context, context.getString(R.string.conuse_lock_title)));
        boolean on = SharedConfig.passcodeHash.length() > 0;
        if (!on) {
            card.addView(Ui.small(context, context.getString(R.string.conuse_lock_off), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
            card.addView(Ui.row(context, context.getString(R.string.conuse_lock_turn_on), R.drawable.msg_permissions, false, () -> {
                SharedConfig.useFingerprintLock = true;
                SharedConfig.saveConfig();
                presentFragment(new PasscodeActivity(PasscodeActivity.TYPE_SETUP_CODE));
            }));
            return;
        }
        card.addView(Ui.small(context, context.getString(R.string.conuse_lock_on), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        boolean fp = fingerprintAvailable(context);
        card.addView(Ui.check(context, context.getString(R.string.conuse_lock_fingerprint),
                fp ? context.getString(R.string.conuse_lock_fingerprint_sub) : context.getString(R.string.conuse_lock_no_fingerprint),
                SharedConfig.useFingerprintLock, true, v -> {
                    SharedConfig.useFingerprintLock = v;
                    SharedConfig.saveConfig();
                }));
        card.addView(Ui.row(context, context.getString(R.string.conuse_lock_manage), R.drawable.msg_permissions, false,
                () -> presentFragment(new PasscodeActivity(PasscodeActivity.TYPE_ENTER_CODE_TO_MANAGE_SETTINGS))));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (card != null && getParentActivity() != null) {
            build(getParentActivity());
        }
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import com.conuse.ui.Ui;
import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.ai.provider.AiKey;
import com.conuse.ai.provider.AiKeys;
import com.conuse.ai.provider.KeyVault;
import com.conuse.ai.provider.ProviderClient;
import com.conuse.ai.provider.ProviderPool;
import com.conuse.ai.provider.ProviderType;
import com.conuse.ai.provider.UsageBook;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** AI providers: all keys with status, real error text, usage, Default / Test / Edit / reorder. */
public class AiProvidersActivity extends BaseFragment {

    /** Key saved in the editor that should be tested as soon as this screen shows again. */
    static long testAfterSave;

    private LinearLayout content;
    /** Live result of the last Test per key (shown until the screen is left). */
    private final Map<Long, String> testResults = new HashMap<>();

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ai_providers_title));
        View[] root = new View[1];
        content = Ui.scroll(context, root);
        fragmentView = root[0];
        build(context);
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (content != null && getParentActivity() != null) {
            build(getParentActivity());
            if (testAfterSave != 0) {
                AiKey k = AiKeys.get(testAfterSave);
                testAfterSave = 0;
                if (k != null) {
                    runTest(getParentActivity(), k);
                }
            }
        }
    }

    private void build(Context context) {
        content.removeAllViews();

        LinearLayout total = Ui.card(context, content);
        total.addView(Ui.header(context, context.getString(R.string.conuse_ai_usage_all)));
        addUsage(context, total, AiKeys.totalUsage());
        total.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ai_add_key), true,
                () -> presentFragment(new AiKeyEditActivity(0)))));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_providers_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_providers_info_hinglish)));

        List<AiKey> keys = AiKeys.list();
        if (keys.isEmpty()) {
            content.addView(Ui.info(context, context.getString(R.string.conuse_ai_no_keys)));
            return;
        }
        for (int i = 0; i < keys.size(); i++) {
            addKey(context, keys.get(i), i, keys.size());
        }
    }

    private void addUsage(Context context, LinearLayout card, UsageBook.Summary s) {
        int gray = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        card.addView(Ui.small(context, line(context, R.string.conuse_ai_today, s.today), gray));
        card.addView(Ui.small(context, line(context, R.string.conuse_ai_week, s.week), gray));
        card.addView(Ui.small(context, line(context, R.string.conuse_ai_total, s.total), gray));
    }

    private static String line(Context context, int label, UsageBook.Counts c) {
        return context.getString(R.string.conuse_ai_usage_line, context.getString(label), (int) c.replies, Ui.compact(c.input), Ui.compact(c.output));
    }

    private void addKey(Context context, AiKey key, int index, int count) {
        LinearLayout card = Ui.card(context, content);
        String title = key.displayName() + (key.isDefault ? "  ★ " + context.getString(R.string.conuse_ai_default) : "");
        card.addView(Ui.header(context, title));
        int gray = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        String modelText = key.model.isEmpty() ? context.getString(R.string.conuse_ai_model_pending)
                : key.model + (key.autoModel ? "  " + context.getString(R.string.conuse_ai_model_auto_tag) : "");
        card.addView(Ui.small(context, key.type.title + " · " + modelText, gray));

        String state;
        int color;
        switch (key.state) {
            case WORKING:
                state = context.getString(R.string.conuse_ai_state_working) + (key.lastLatencyMs > 0 ? " · " + key.lastLatencyMs + " ms" : "");
                color = Theme.getColor(Theme.key_windowBackgroundWhiteGreenText);
                break;
            case INVALID_KEY:
                state = context.getString(R.string.conuse_ai_state_invalid);
                color = Theme.getColor(Theme.key_text_RedRegular);
                break;
            case RATE_LIMITED:
                state = context.getString(R.string.conuse_ai_state_rate);
                color = 0xFFE0A000;
                break;
            case ERROR:
                state = context.getString(R.string.conuse_ai_state_error);
                color = Theme.getColor(Theme.key_text_RedRegular);
                break;
            default:
                state = context.getString(R.string.conuse_ai_state_untested);
                color = gray;
                break;
        }
        TextView stateView = Ui.small(context, state, color);
        card.addView(stateView);
        if (!key.stateText.isEmpty() && key.state != AiKey.State.WORKING) {
            card.addView(Ui.small(context, key.stateText, color));
        }
        String test = testResults.get(key.id);
        if (test != null) {
            card.addView(Ui.small(context, test, Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader)));
        }
        addUsage(context, card, AiKeys.usage(key.id));

        card.addView(Ui.check(context, context.getString(R.string.conuse_ai_enabled), null, key.enabled, false,
                on -> {
                    AiKeys.setEnabled(key.id, on);
                }));

        TextView def = Ui.button(context, context.getString(key.isDefault ? R.string.conuse_ai_default : R.string.conuse_ai_make_default), key.isDefault,
                () -> {
                    AiKeys.toggleDefault(key.id);
                    build(context);
                });
        TextView testBtn = Ui.button(context, context.getString(R.string.conuse_ai_test), false, () -> runTest(context, key));
        TextView modelBtn = Ui.button(context, context.getString(R.string.conuse_ai_choose_model), false, () -> chooseModel(context, key));
        card.addView(Ui.buttonRow(context, def, testBtn, modelBtn));

        TextView edit = Ui.button(context, context.getString(R.string.conuse_ai_edit), false, () -> presentFragment(new AiKeyEditActivity(key.id)));
        TextView up = Ui.button(context, context.getString(R.string.conuse_ai_up), false, () -> {
            AiKeys.move(key.id, -1);
            build(context);
        });
        TextView down = Ui.button(context, context.getString(R.string.conuse_ai_down), false, () -> {
            AiKeys.move(key.id, 1);
            build(context);
        });
        up.setEnabled(index > 0);
        up.setAlpha(index > 0 ? 1f : 0.4f);
        down.setEnabled(index < count - 1);
        down.setAlpha(index < count - 1 ? 1f : 0.4f);
        TextView delete = Ui.button(context, context.getString(R.string.conuse_ai_delete), false, () -> confirmDelete(context, key));
        card.addView(Ui.buttonRow(context, edit, up, down, delete));
    }

    interface OnModelPicked {
        void onPicked(String model);
    }

    /** Loads the provider's model list and shows a picker dialog, marking {@code currentModel}. */
    static void pickModelDialog(BaseFragment fragment, Context context, AiKey probe, String secret, String currentModel, OnModelPicked onPicked) {
        if (probe.type == ProviderType.CUSTOM && !probe.effectiveBaseUrl().startsWith("http")) {
            Toast.makeText(context, context.getString(R.string.conuse_ai_key_missing_url), Toast.LENGTH_SHORT).show();
            return;
        }
        if (secret == null || secret.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.conuse_ai_key_missing_secret), Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(context, context.getString(R.string.conuse_ai_loading_models), Toast.LENGTH_SHORT).show();
        ProviderPool.EXECUTOR.execute(() -> {
            List<String> models = null;
            String error = null;
            try {
                models = ProviderClient.listModels(probe, secret);
            } catch (ProviderClient.ProviderException e) {
                error = e.getMessage();
            }
            final List<String> result = models;
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (fragment.getParentActivity() == null) {
                    return;
                }
                if (result == null) {
                    Toast.makeText(context, err, Toast.LENGTH_LONG).show();
                    return;
                }
                CharSequence[] items = new CharSequence[result.size()];
                String cur = currentModel == null ? "" : currentModel.trim();
                for (int i = 0; i < result.size(); i++) {
                    String m = result.get(i);
                    items[i] = m.equals(cur) ? "✓ " + m : m;
                }
                AlertDialog.Builder b = new AlertDialog.Builder(context);
                b.setTitle(context.getString(R.string.conuse_ai_choose_model));
                b.setItems(items, (d, which) -> onPicked.onPicked(result.get(which)));
                fragment.showDialog(b.create());
            });
        });
    }

    private void chooseModel(Context context, AiKey key) {
        String s = KeyVault.get(key.id);
        pickModelDialog(this, context, key.copy(), s, key.model, picked -> {
            AiKeys.setModel(key.id, picked, false);
            Toast.makeText(context, context.getString(R.string.conuse_ai_model_changed, picked), Toast.LENGTH_SHORT).show();
            AiKey updated = AiKeys.get(key.id);
            if (updated != null) {
                runTest(context, updated);
            } else {
                build(context);
            }
        });
    }

    private void runTest(Context context, AiKey key) {
        testResults.put(key.id, context.getString(R.string.conuse_ai_testing));
        build(context);
        ProviderPool.EXECUTOR.execute(() -> {
            ProviderPool.Outcome out = ProviderPool.test(key.id);
            AndroidUtilities.runOnUIThread(() -> {
                String text = out.ok
                        ? context.getString(R.string.conuse_ai_test_ok, clip(out.result.text), (int) out.result.latencyMs)
                        : context.getString(R.string.conuse_ai_test_fail, out.lastError());
                testResults.put(key.id, text);
                if (content != null && getParentActivity() != null) {
                    build(context);
                }
            });
        });
    }

    private static String clip(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    private void confirmDelete(Context context, AiKey key) {
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_delete));
        b.setMessage(context.getString(R.string.conuse_ai_delete_confirm, key.displayName()));
        b.setPositiveButton(context.getString(R.string.conuse_ai_delete), (d, w) -> {
            AiKeys.delete(key.id);
            testResults.remove(key.id);
            build(context);
        });
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = b.create();
        showDialog(dialog);
        TextView button = (TextView) dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (button != null) {
            button.setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
    }
}

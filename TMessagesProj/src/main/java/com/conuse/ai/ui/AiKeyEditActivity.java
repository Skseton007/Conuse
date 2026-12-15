/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import com.conuse.ui.Ui;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.ai.provider.AiKey;
import com.conuse.ai.provider.AiKeys;
import com.conuse.ai.provider.KeyVault;
import com.conuse.ai.provider.ProviderType;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/** Add or edit one key: label, provider, model, base URL (Custom), secret, enabled. */
public class AiKeyEditActivity extends BaseFragment {

    private final long keyId;
    private AiKey key;
    private TextView providerRow;
    private EditText label;
    private EditText model;
    private EditText baseUrl;
    private EditText secret;
    private LinearLayout baseUrlBox;
    private TextView serverInfo;

    public AiKeyEditActivity(long keyId) {
        this.keyId = keyId;
    }

    @Override
    public View createView(Context context) {
        AiKey existing = keyId == 0 ? null : AiKeys.get(keyId);
        key = existing != null ? existing : new AiKey();
        Ui.setupActionBar(this, actionBar, context.getString(existing != null ? R.string.conuse_ai_key_edit : R.string.conuse_ai_key_new));

        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];

        LinearLayout card = Ui.card(context, content);
        card.addView(Ui.header(context, context.getString(R.string.conuse_ai_key_provider)));
        providerRow = Ui.body(context, key.type.title + "  ▾");
        providerRow.setBackground(Theme.getSelectorDrawable(true));
        providerRow.setPadding(dp(21), dp(10), dp(21), dp(10));
        providerRow.setOnClickListener(v -> pickProvider(context));
        card.addView(providerRow);

        serverInfo = Ui.small(context, "", Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        card.addView(serverInfo);
        label = field(context, card, context.getString(R.string.conuse_ai_key_label), key.label);
        model = field(context, card, key.type.modelHint, key.model);
        baseUrlBox = new LinearLayout(context);
        baseUrlBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(baseUrlBox);
        baseUrl = field(context, baseUrlBox, context.getString(R.string.conuse_ai_key_base_url), key.baseUrl);
        baseUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        boolean saved = existing != null && KeyVault.has(existing.id);
        secret = field(context, card, context.getString(saved ? R.string.conuse_ai_key_secret_saved : R.string.conuse_ai_key_secret), "");
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secret.setTypeface(android.graphics.Typeface.DEFAULT);

        card.addView(Ui.check(context, context.getString(R.string.conuse_ai_enabled), null, key.enabled, false, on -> key.enabled = on));
        card.addView(Ui.buttonRow(context,
                Ui.button(context, context.getString(R.string.conuse_ai_save), true, () -> save(context)),
                Ui.button(context, context.getString(R.string.conuse_ai_choose_model), false, () -> chooseModel(context))));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_key_info)));
        updateProvider();
        return fragmentView;
    }

    private EditText field(Context context, LinearLayout parent, String hint, String value) {
        EditText e = Ui.edit(context, hint, value, false);
        parent.addView(e, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 17, 4, 17, 4));
        return e;
    }

    private void updateProvider() {
        providerRow.setText(key.type.title + "  ▾");
        model.setHint(getParentActivity() == null ? "" : getParentActivity().getString(R.string.conuse_ai_key_model_auto));
        baseUrlBox.setVisibility(key.type == ProviderType.CUSTOM ? View.VISIBLE : View.GONE);
        if (key.type == ProviderType.CUSTOM) {
            serverInfo.setVisibility(View.GONE);
        } else {
            serverInfo.setVisibility(View.VISIBLE);
            serverInfo.setText(getParentActivity() == null ? key.type.defaultBaseUrl
                    : getParentActivity().getString(R.string.conuse_ai_key_server, key.type.defaultBaseUrl));
        }
    }

    private void pickProvider(Context context) {
        ProviderType[] types = ProviderType.values();
        CharSequence[] items = new CharSequence[types.length];
        for (int i = 0; i < types.length; i++) {
            items[i] = types[i].title;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_key_provider));
        b.setItems(items, (d, which) -> {
            key.type = types[which];
            updateProvider();
        });
        showDialog(b.create());
    }

    private void save(Context context) {
        String previousModel = key.model;
        key.label = label.getText().toString().trim();
        key.model = model.getText().toString().trim();
        // empty = Conuse picks the model; an untouched auto-picked name stays "auto"
        key.autoModel = key.model.isEmpty() || (key.autoModel && key.model.equals(previousModel));
        key.baseUrl = key.type == ProviderType.CUSTOM ? baseUrl.getText().toString().trim() : "";
        String s = secret.getText().toString().trim();
        if (key.type == ProviderType.CUSTOM && !key.baseUrl.startsWith("http")) {
            toast(context, R.string.conuse_ai_key_missing_url);
            return;
        }
        if (key.id == 0 && s.isEmpty()) {
            toast(context, R.string.conuse_ai_key_missing_secret);
            return;
        }
        if (!AiKeys.save(key, s.isEmpty() ? null : s)) {
            toast(context, R.string.conuse_ai_key_save_failed);
            return;
        }
        secret.setText("");
        AiProvidersActivity.testAfterSave = key.id; // show status and the picked model right away
        finishFragment();
    }

    /** Loads the provider's model list with the typed (or saved) key and lets the user pick one. */
    private void chooseModel(Context context) {
        AiKey probe = key.copy();
        if (probe.type == ProviderType.CUSTOM) {
            probe.baseUrl = baseUrl.getText().toString().trim();
        }
        String typed = secret.getText().toString().trim();
        String s = !typed.isEmpty() ? typed : (key.id != 0 ? KeyVault.get(key.id) : null);
        AiProvidersActivity.pickModelDialog(this, context, probe, s, model.getText().toString().trim(), picked -> {
            model.setText(picked);
            key.autoModel = false;
        });
    }

    private static void toast(Context context, int res) {
        Toast.makeText(context, context.getString(res), Toast.LENGTH_SHORT).show();
    }
}

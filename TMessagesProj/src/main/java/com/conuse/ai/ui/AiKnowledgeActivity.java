/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.ui;

import com.conuse.ui.Ui;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.conuse.ai.AiSettings;
import com.conuse.ai.TelegramBridge;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Channels the AI may use, topic → post mapping (sent as copies without "Forwarded from") and the
 * one place payment details are read from. Settings are for the account that is open now.
 */
public class AiKnowledgeActivity extends BaseFragment {

    private LinearLayout content;
    private String paymentPreview;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_ai_knowledge_title));
        View[] root = new View[1];
        content = Ui.scroll(context, root);
        fragmentView = root[0];
        build(context);
        return fragmentView;
    }

    private List<TLRPC.Chat> channels() {
        MessagesController mc = getMessagesController();
        List<TLRPC.Chat> out = new ArrayList<>();
        for (TLRPC.Dialog d : new ArrayList<>(mc.getAllDialogs())) {
            if (!DialogObject.isChatDialog(d.id)) {
                continue;
            }
            TLRPC.Chat chat = mc.getChat(-d.id);
            if (chat != null && ChatObject.isChannelAndNotMegaGroup(chat) && !ChatObject.isNotInChat(chat)) {
                out.add(chat);
            }
        }
        return out;
    }

    private void build(Context context) {
        content.removeAllViews();
        TLRPC.User me = UserConfig.getInstance(currentAccount).getCurrentUser();
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_account_note, me == null ? "" : UserObject.getUserName(me))));

        // Allowed channels
        LinearLayout allowedCard = Ui.card(context, content);
        allowedCard.addView(Ui.header(context, context.getString(R.string.conuse_ai_allowed_channels)));
        Set<Long> allowed = AiSettings.allowedChannels(currentAccount);
        List<TLRPC.Chat> channels = channels();
        if (channels.isEmpty()) {
            allowedCard.addView(Ui.small(context, context.getString(R.string.conuse_ai_no_channels), Theme.getColor(Theme.key_windowBackgroundWhiteGrayText)));
        }
        for (int i = 0; i < channels.size(); i++) {
            TLRPC.Chat chat = channels.get(i);
            allowedCard.addView(Ui.check(context, chat.title, null, allowed.contains(chat.id), i < channels.size() - 1,
                    on -> AiSettings.setChannelAllowed(currentAccount, chat.id, on)));
        }
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_allowed_info)));

        // Topics
        LinearLayout topics = Ui.card(context, content);
        topics.addView(Ui.header(context, context.getString(R.string.conuse_ai_topics)));
        List<AiSettings.Knowledge> list = AiSettings.knowledge(currentAccount);
        for (int i = 0; i < list.size(); i++) {
            AiSettings.Knowledge k = list.get(i);
            final int index = i;
            TextView row = Ui.body(context, k.topic + "\n→ " + k.link + (allowed.contains(k.channelId) ? "" : "  ⚠"));
            row.setBackground(Theme.getSelectorDrawable(true));
            row.setOnClickListener(v -> editTopic(context, index));
            topics.addView(row);
        }
        topics.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ai_add_topic), false, () -> editTopic(context, -1))));
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_topics_info)));

        // Payment
        LinearLayout pay = Ui.card(context, content);
        pay.addView(Ui.header(context, context.getString(R.string.conuse_ai_payment)));
        String label = AiSettings.paymentPeer(currentAccount) == 0 ? context.getString(R.string.conuse_ai_payment_none) : AiSettings.paymentLabel(currentAccount);
        pay.addView(Ui.rowValue(context, context.getString(R.string.conuse_ai_payment_source), label, R.drawable.msg_pin, true, () -> pickPayment(context)));
        if (AiSettings.paymentPeer(currentAccount) != 0) {
            pay.addView(Ui.buttonRow(context, Ui.button(context, context.getString(R.string.conuse_ai_payment_check), false, () -> checkPayment(context))));
        }
        if (paymentPreview != null) {
            pay.addView(Ui.small(context, paymentPreview, Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader)));
        }
        content.addView(Ui.info(context, context.getString(R.string.conuse_ai_payment_info)));
    }

    private void editTopic(Context context, int index) {
        List<AiSettings.Knowledge> list = AiSettings.knowledge(currentAccount);
        AiSettings.Knowledge current = index >= 0 && index < list.size() ? list.get(index) : null;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        EditText topic = Ui.edit(context, context.getString(R.string.conuse_ai_topic), current == null ? "" : current.topic, false);
        EditText link = Ui.edit(context, context.getString(R.string.conuse_ai_post_link), current == null ? "" : current.link, false);
        box.addView(topic, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        box.addView(link, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_topics));
        b.setView(box);
        b.setPositiveButton(context.getString(R.string.conuse_ai_save), (d, w) -> {
            String t = topic.getText().toString().trim();
            String l = link.getText().toString().trim();
            if (t.isEmpty() || l.isEmpty()) {
                return;
            }
            TelegramBridge.resolvePostLink(currentAccount, l, ref -> {
                Context c = getParentActivity();
                if (c == null) {
                    return;
                }
                if (ref.error != null) {
                    Toast.makeText(c, ref.error, Toast.LENGTH_LONG).show();
                    return;
                }
                if (!AiSettings.allowedChannels(currentAccount).contains(ref.channelId)) {
                    Toast.makeText(c, c.getString(R.string.conuse_ai_topic_not_allowed, ref.title), Toast.LENGTH_LONG).show();
                    return;
                }
                List<AiSettings.Knowledge> l2 = AiSettings.knowledge(currentAccount);
                AiSettings.Knowledge k = new AiSettings.Knowledge();
                k.topic = t;
                k.link = l;
                k.channelId = ref.channelId;
                k.messageId = ref.messageId;
                if (index >= 0 && index < l2.size()) {
                    l2.set(index, k);
                } else {
                    l2.add(k);
                }
                AiSettings.setKnowledge(currentAccount, l2);
                build(c);
            });
        });
        if (current != null) {
            b.setNeutralButton(context.getString(R.string.conuse_ai_delete), (d, w) -> {
                List<AiSettings.Knowledge> l2 = AiSettings.knowledge(currentAccount);
                if (index < l2.size()) {
                    l2.remove(index);
                }
                AiSettings.setKnowledge(currentAccount, l2);
                build(context);
            });
        }
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private void pickPayment(Context context) {
        CharSequence[] items = {
                context.getString(R.string.conuse_ai_payment_saved_pinned),
                context.getString(R.string.conuse_ai_payment_channel_pinned),
                context.getString(R.string.conuse_ai_payment_post),
                context.getString(R.string.conuse_ai_payment_clear)};
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_payment_source));
        b.setItems(items, (d, which) -> {
            paymentPreview = null;
            if (which == 0) {
                long self = UserConfig.getInstance(currentAccount).getClientUserId();
                AiSettings.setPaymentSource(currentAccount, self, 0, context.getString(R.string.conuse_ai_payment_saved_pinned));
                build(context);
            } else if (which == 1) {
                pickChannelForPinned(context);
            } else if (which == 2) {
                askPostLink(context);
            } else {
                AiSettings.setPaymentSource(currentAccount, 0, 0, "");
                build(context);
            }
        });
        showDialog(b.create());
    }

    private void pickChannelForPinned(Context context) {
        Set<Long> allowed = AiSettings.allowedChannels(currentAccount);
        List<TLRPC.Chat> list = new ArrayList<>();
        for (TLRPC.Chat c : channels()) {
            if (allowed.contains(c.id)) {
                list.add(c);
            }
        }
        if (list.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.conuse_ai_allowed_info), Toast.LENGTH_LONG).show();
            return;
        }
        CharSequence[] items = new CharSequence[list.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = list.get(i).title;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_pick_channel));
        b.setItems(items, (d, which) -> {
            TLRPC.Chat c = list.get(which);
            AiSettings.setPaymentSource(currentAccount, -c.id, 0, "📌 " + c.title);
            build(context);
        });
        showDialog(b.create());
    }

    private void askPostLink(Context context) {
        EditText link = Ui.edit(context, context.getString(R.string.conuse_ai_post_link), "", false);
        LinearLayout box = new LinearLayout(context);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        box.addView(link, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(context.getString(R.string.conuse_ai_payment_post));
        b.setView(box);
        b.setPositiveButton(context.getString(R.string.conuse_ai_save), (d, w) -> {
            String l = link.getText().toString().trim();
            TelegramBridge.resolvePostLink(currentAccount, l, ref -> {
                Context c = getParentActivity();
                if (c == null) {
                    return;
                }
                if (ref.error != null) {
                    Toast.makeText(c, ref.error, Toast.LENGTH_LONG).show();
                    return;
                }
                if (!AiSettings.allowedChannels(currentAccount).contains(ref.channelId)) {
                    Toast.makeText(c, c.getString(R.string.conuse_ai_topic_not_allowed, ref.title), Toast.LENGTH_LONG).show();
                    return;
                }
                AiSettings.setPaymentSource(currentAccount, -ref.channelId, ref.messageId, l);
                build(c);
            });
        });
        b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private void checkPayment(Context context) {
        paymentPreview = context.getString(R.string.conuse_ai_checking);
        build(context);
        TelegramBridge.fetchMessage(currentAccount, AiSettings.paymentPeer(currentAccount), AiSettings.paymentMessageId(currentAccount), msg -> {
            if (msg == null) {
                paymentPreview = context.getString(R.string.conuse_ai_payment_not_found);
            } else {
                boolean media = msg.media != null && !(msg.media instanceof TLRPC.TL_messageMediaEmpty) && !(msg.media instanceof TLRPC.TL_messageMediaWebPage);
                String text = msg.message == null ? "" : msg.message;
                if (text.length() > 300) {
                    text = text.substring(0, 300) + "…";
                }
                paymentPreview = context.getString(R.string.conuse_ai_payment_preview, text + (media ? "\n" + context.getString(R.string.conuse_ai_payment_media) : ""));
            }
            if (getParentActivity() != null) {
                build(context);
            }
        });
    }
}

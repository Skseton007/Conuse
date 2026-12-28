/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.forward;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.channels.ForwardJob;
import com.conuse.channels.JobRunner;
import com.conuse.channels.Tg;
import com.conuse.channels.core.ForwardPlan;
import com.conuse.channels.core.Pacer;
import com.conuse.channels.ui.ChannelToolsActivity;
import com.conuse.ui.L;
import com.conuse.ui.Ui;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * "Select many": from the chosen post on, take 10 / 100 / 1000 / any number of posts, or everything
 * up to the newest one, then forward them all (an album counts as one post).
 */
public final class RangeForward {

    private final BaseFragment fragment;
    private final int account;
    private final long dialogId;
    private final int topicId;
    private final int fromId;
    /** 0 = up to the newest. */
    private int count;

    private final List<TLRPC.Message> found = new ArrayList<>();
    private boolean cancelled;
    private AlertDialog progress;

    private RangeForward(BaseFragment fragment, int account, long dialogId, int topicId, int fromId) {
        this.fragment = fragment;
        this.account = account;
        this.dialogId = dialogId;
        this.topicId = topicId;
        this.fromId = fromId;
    }

    /** @param topicId a forum topic or comment thread, 0 = the whole chat */
    public static void start(BaseFragment fragment, int account, long dialogId, int topicId, int fromId) {
        if (fragment.getParentActivity() == null || fromId <= 0) {
            return;
        }
        new RangeForward(fragment, account, dialogId, topicId, fromId).askCount();
    }

    private void askCount() {
        CharSequence[] items = {
                L.t("10 posts", "10 पोस्ट"),
                L.t("100 posts", "100 पोस्ट"),
                L.t("1000 posts", "1000 पोस्ट"),
                L.t("Other number…", "कोई और संख्या…"),
                L.t("Everything up to the newest", "सबसे नई पोस्ट तक सब")
        };
        fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity())
                .setTitle(L.t("Select from this post", "इस पोस्ट से चुनें"))
                .setItems(items, (d, which) -> {
                    if (which == 3) {
                        askNumber();
                        return;
                    }
                    count = which == 0 ? 10 : which == 1 ? 100 : which == 2 ? 1000 : 0;
                    collect();
                })
                .create());
    }

    private void askNumber() {
        Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        EditText edit = Ui.edit(context, L.t("How many posts", "कितनी पोस्ट"), "", false);
        edit.setInputType(InputType.TYPE_CLASS_NUMBER);
        FrameLayout box = new FrameLayout(context);
        box.setPadding(dp(22), 0, dp(22), 0);
        box.addView(edit);
        fragment.showDialog(new AlertDialog.Builder(context)
                .setTitle(L.t("Select from this post", "इस पोस्ट से चुनें"))
                .setView(box)
                .setPositiveButton(L.t("Select", "चुनें"), (d, w) -> {
                    try {
                        count = Integer.parseInt(edit.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        return;
                    }
                    if (count > 0) {
                        collect();
                    }
                })
                .setNegativeButton(L.t("Cancel", "रद्द करें"), null)
                .create());
    }

    private void collect() {
        Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        progress = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER);
        progress.setOnCancelListener(d -> cancelled = true);
        progress.show();
        page(fromId, fromId - 1);
    }

    /** Reads upwards (towards newer posts), 100 at a time. {@code last} = highest id already seen. */
    private void page(int offsetId, int last) {
        if (cancelled) {
            return;
        }
        TLRPC.InputPeer peer = MessagesController.getInstance(account).getInputPeer(dialogId);
        TLObject req;
        if (topicId > 1) {
            TLRPC.TL_messages_getReplies r = new TLRPC.TL_messages_getReplies();
            r.peer = peer;
            r.msg_id = topicId;
            r.offset_id = offsetId;
            r.add_offset = -100;
            r.limit = 100;
            req = r;
        } else {
            TLRPC.TL_messages_getHistory r = new TLRPC.TL_messages_getHistory();
            r.peer = peer;
            r.offset_id = offsetId;
            r.add_offset = -100;
            r.limit = 100;
            req = r;
        }
        Tg.read(account, req, (response, error) -> {
            if (cancelled) {
                return;
            }
            if (error != null) {
                dismiss();
                toast(Pacer.explain(error.text));
                return;
            }
            List<TLRPC.Message> fresh = new ArrayList<>();
            if (response instanceof TLRPC.messages_Messages) {
                for (TLRPC.Message m : ((TLRPC.messages_Messages) response).messages) {
                    if (m.id > last) {
                        fresh.add(m);
                    }
                }
            }
            if (fresh.isEmpty()) {
                finish();
                return;
            }
            Collections.sort(fresh, (a, b) -> Integer.compare(a.id, b.id));
            for (TLRPC.Message m : fresh) {
                // General (topic 1) reads the whole group: posts of other topics are left out
                boolean otherTopic = topicId == 1 && m.reply_to != null && m.reply_to.forum_topic;
                if (!(m instanceof TLRPC.TL_messageService) && !(m instanceof TLRPC.TL_messageEmpty) && !otherTopic) {
                    found.add(m);
                }
            }
            int newest = fresh.get(fresh.size() - 1).id;
            // one post more than asked, so that the last album is whole
            if (count > 0 && posts(found) > count) {
                finish();
                return;
            }
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> page(newest + 1, newest), 350);
        });
    }

    private static int posts(List<TLRPC.Message> messages) {
        int n = 0;
        long group = 0;
        for (TLRPC.Message m : messages) {
            if (m.grouped_id == 0 || m.grouped_id != group) {
                n++;
            }
            group = m.grouped_id;
        }
        return n;
    }

    private void dismiss() {
        if (progress != null) {
            progress.dismiss();
            progress = null;
        }
    }

    private void toast(String text) {
        Context context = fragment.getParentActivity();
        if (context != null) {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show();
        }
    }

    private void finish() {
        dismiss();
        Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        List<ForwardPlan.Item> items = new ArrayList<>();
        int posts = 0;
        int blocked = 0;
        long group = 0;
        for (TLRPC.Message m : found) {
            boolean newPost = m.grouped_id == 0 || m.grouped_id != group;
            if (newPost && count > 0 && posts == count) {
                break;
            }
            group = m.grouped_id;
            if (newPost) {
                posts++;
            }
            // protected and self-destructing posts cannot be forwarded by anyone
            if (m.noforwards || (m.media != null && m.media.ttl_seconds != 0)) {
                blocked++;
                continue;
            }
            int reply = m.reply_to != null && m.reply_to.reply_to_peer_id == null ? m.reply_to.reply_to_msg_id : 0;
            items.add(new ForwardPlan.Item(m.id, m.grouped_id, reply));
        }
        TLRPC.Chat chat = DialogObject.isUserDialog(dialogId) ? null : MessagesController.getInstance(account).getChat(-dialogId);
        if (chat != null && chat.noforwards) {
            toast(L.t("This chat has forwarding turned off.", "इस chat में forward बंद है।"));
            return;
        }
        if (items.isEmpty()) {
            toast(L.t("Nothing here can be forwarded.", "यहाँ forward करने लायक कुछ नहीं है।"));
            return;
        }
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        CheckBoxCell showSender = new CheckBoxCell(context, 1, fragment.getResourceProvider());
        showSender.setText(L.t("Show sender's name", "भेजने वाले का नाम दिखाएँ"), "", !ForwardTag.hide(), false);
        showSender.setBackground(Theme.getSelectorDrawable(false));
        showSender.setOnClickListener(v -> showSender.setChecked(!showSender.isChecked(), true));
        box.addView(showSender);
        String text = L.t("Posts: ", "पोस्ट: ") + posts + " (" + items.size() + L.t(" messages)", " message)");
        if (blocked > 0) {
            text += "\n" + L.t("Cannot be forwarded: ", "forward नहीं हो सकते: ") + blocked;
        }
        fragment.showDialog(new AlertDialog.Builder(context)
                .setTitle(L.t("Selected", "चुनी गई"))
                .setMessage(text)
                .setView(box)
                .setPositiveButton(L.t("Forward to…", "आगे भेजें…"), (d, w) -> pickChats(ForwardPlan.steps(items), showSender.isChecked()))
                .setNegativeButton(L.t("Cancel", "रद्द करें"), null)
                .create());
    }

    private void pickChats(List<ForwardPlan.Step> steps, boolean showSender) {
        if (JobRunner.get().current() != null || JobRunner.get().savedUnfinished() != null) {
            toast(L.t("Another job is still open in Channel Tools. Finish or discard it first.",
                    "Channel Tools में एक काम अभी बाकी है। पहले उसे पूरा करें या हटाएँ।"));
            fragment.presentFragment(new ChannelToolsActivity());
            return;
        }
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putBoolean("canSelectTopics", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
        args.putInt("messagesCount", steps.size());
        DialogsActivity picker = new DialogsActivity(args);
        picker.setCurrentAccount(account);
        picker.setDelegate((dialogs, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            ArrayList<MessagesStorage.TopicKey> chats = new ArrayList<>();
            for (MessagesStorage.TopicKey key : dids) {
                if (!DialogObject.isEncryptedDialog(key.dialogId)) {
                    chats.add(key);
                }
            }
            if (chats.isEmpty()) {
                return false;
            }
            long[] targets = new long[chats.size()];
            int[] topics = new int[chats.size()];
            for (int i = 0; i < targets.length; i++) {
                targets[i] = chats.get(i).dialogId;
                topics[i] = (int) chats.get(i).topicId;
            }
            JobRunner.get().start(new ForwardJob(account, dialogId, targets, topics, showSender, steps));
            if (topicsFragment != null) {
                topicsFragment.removeSelfFromStack();
            }
            dialogs.presentFragment(new ChannelToolsActivity(), true);
            return true;
        });
        fragment.presentFragment(picker);
    }

    /** After the app was closed in the middle of a forward: it goes on by itself. */
    public static void resumeSaved() {
        org.json.JSONObject saved = JobRunner.get().savedUnfinished();
        if (saved == null || !ForwardJob.KIND.equals(saved.optString("kind"))) {
            return;
        }
        com.conuse.channels.ChannelJob job = com.conuse.channels.ChannelJob.fromJson(saved);
        if (job == null || !org.telegram.messenger.UserConfig.getInstance(job.account).isClientActivated()) {
            return;
        }
        MessagesStorage storage = MessagesStorage.getInstance(job.account);
        // chats and users are on the disk; the job needs them in memory for the requests
        MessagesController.getInstance(job.account).loadDialogs(0, 0, 100, true);
        storage.getStorageQueue().postRunnable(() ->
                org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> JobRunner.get().start(job), 3000));
    }
}

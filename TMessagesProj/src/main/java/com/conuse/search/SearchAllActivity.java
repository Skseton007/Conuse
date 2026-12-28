/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.search;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.conuse.accounts.AccountOrder;
import com.conuse.accounts.AccountSlots;
import com.conuse.channels.Tg;
import com.conuse.ui.L;
import com.conuse.ui.Ui;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.TopicsFragment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One search box for every ID. The open ID's results come first, then the other IDs' (named);
 * chats that are nowhere joined are offered in the open (or chosen) ID only. A tap switches to the
 * ID the result belongs to and opens it, a message result at that message.
 */
public final class SearchAllActivity extends BaseFragment {

    private static final Pattern LINK = Pattern.compile("^(?:(?:https?://)?(?:t\\.me|telegram\\.me|telegram\\.dog)/\\S+|tg://\\S+|@[A-Za-z0-9_]{3,})$",
            Pattern.CASE_INSENSITIVE);
    /** IDs asked at the same time. */
    private static final int PARALLEL = 3;

    /** The text stays, so "Back" to the search shows it again. */
    private static String lastQuery = "";

    private static final class Hit {
        int account;
        long dialogId;
        TLObject peer;
        int messageId;
        String title;
        String line;
    }

    private static final class Found {
        final Map<Long, Hit> chats = new LinkedHashMap<>();
        final List<Hit> messages = new ArrayList<>();
        boolean busy;
    }

    private final List<Integer> accounts = new ArrayList<>();
    private final Map<Integer, Found> found = new LinkedHashMap<>();
    private final Map<Long, Hit> everywhere = new LinkedHashMap<>();
    private final ArrayList<Integer> waiting = new ArrayList<>();
    private EditText input;
    private LinearLayout list;
    private LinearLayout chips;
    private int generation;
    /** -1 = all IDs. */
    private int only = -1;
    private final Runnable search = this::search;
    private final Runnable draw = this::draw;

    /** The ID new chats are opened and joined in. */
    private int home() {
        return only >= 0 ? only : UserConfig.selectedAccount;
    }

    private static String idName(int account) {
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        return user == null ? "ID " + (account + 1) : UserObject.getUserName(user);
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(L.t("Search all IDs", "सारे IDs में खोजें"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        accounts.clear();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (AccountSlots.isLive(a) && UserConfig.getInstance(a).isClientActivated()) {
                accounts.add(a);
            }
        }
        AccountOrder.sort(accounts);
        // the open ID first
        if (accounts.remove(Integer.valueOf(UserConfig.selectedAccount))) {
            accounts.add(0, UserConfig.selectedAccount);
        }

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        input = Ui.edit(context, L.t("Name, @username, link or words", "नाम, @username, link या शब्द"), lastQuery, false);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(true);
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                AndroidUtilities.cancelRunOnUIThread(search);
                AndroidUtilities.runOnUIThread(search, 400);
            }
        });
        LinearLayout box = new LinearLayout(context);
        box.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        box.setPadding(dp(16), dp(6), dp(16), dp(6));
        box.addView(input, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        root.addView(box, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(context);
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        HorizontalScrollView bar = new HorizontalScrollView(context);
        bar.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bar.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(context);
        chips.setPadding(dp(8), dp(8), dp(8), dp(8));
        bar.addView(chips);
        root.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        fragmentView = root;
        drawChips();
        search();
        AndroidUtilities.runOnUIThread(() -> {
            input.requestFocus();
            AndroidUtilities.showKeyboard(input);
        }, 250);
        return fragmentView;
    }

    @Override
    public void onFragmentDestroy() {
        generation++;
        AndroidUtilities.cancelRunOnUIThread(search);
        AndroidUtilities.cancelRunOnUIThread(draw);
        super.onFragmentDestroy();
    }

    private void drawChips() {
        Context context = chips.getContext();
        chips.removeAllViews();
        chip(context, L.t("All IDs", "सारे IDs"), only == -1, () -> choose(-1));
        for (int account : accounts) {
            chip(context, idName(account), only == account, () -> choose(account));
        }
    }

    private void chip(Context context, String text, boolean on, Runnable click) {
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        chip.setSingleLine(true);
        chip.setPadding(dp(14), dp(7), dp(14), dp(7));
        GradientDrawable back = new GradientDrawable();
        back.setCornerRadius(dp(18));
        back.setColor(Theme.getColor(on ? Theme.key_featuredStickers_addButton : Theme.key_windowBackgroundGray));
        chip.setBackground(back);
        chip.setTextColor(Theme.getColor(on ? Theme.key_featuredStickers_buttonText : Theme.key_windowBackgroundWhiteBlackText));
        chip.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        params.rightMargin = dp(8);
        chips.addView(chip, params);
    }

    private void choose(int account) {
        only = account;
        drawChips();
        search();
    }

    private String query() {
        return input == null ? "" : input.getText().toString().trim();
    }

    private void search() {
        final int now = ++generation;
        final String q = query();
        lastQuery = q;
        found.clear();
        everywhere.clear();
        waiting.clear();
        if (q.length() == 0) {
            draw();
            return;
        }
        for (int account : accounts) {
            if (only >= 0 && account != only) {
                continue;
            }
            Found f = new Found();
            f.busy = true;
            found.put(account, f);
            waiting.add(account);
            local(account, q, now);
        }
        exact(q, now);
        for (int i = 0; i < PARALLEL; i++) {
            next(q, now);
        }
        draw();
    }

    /** A full username is asked for by name too: Telegram's search does not list every bot and channel. */
    private void exact(String q, int now) {
        String name = com.conuse.links.TelegramLinks.searchText(q);
        if (!name.matches("[A-Za-z][A-Za-z0-9_]{3,31}")) {
            return;
        }
        final int account = home();
        MessagesController.getInstance(account).getUserNameResolver().resolve(name, peerId -> {
            if (now != generation || peerId == null || peerId == 0 || peerId == Long.MAX_VALUE) {
                return;
            }
            MessagesController mc = MessagesController.getInstance(account);
            addChat(everywhere, account, peerId > 0 ? mc.getUser(peerId) : mc.getChat(-peerId));
            redraw();
        });
    }

    /** What the phone already knows: no network, also for resting IDs. */
    private void local(int account, String q, int now) {
        MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            ArrayList<Object> result = new ArrayList<>();
            ArrayList<CharSequence> names = new ArrayList<>();
            ArrayList<TLRPC.User> encrypted = new ArrayList<>();
            storage.localSearch(0, com.conuse.links.TelegramLinks.searchText(q).toLowerCase(), result, names, encrypted, null, -1);
            AndroidUtilities.runOnUIThread(() -> {
                Found f = found.get(account);
                if (now != generation || f == null) {
                    return;
                }
                for (Object object : result) {
                    if (object instanceof TLRPC.User || object instanceof TLRPC.Chat) {
                        addChat(f.chats, account, (TLObject) object);
                    }
                }
                redraw();
            });
        });
    }

    /** Telegram's own search of one ID: its chats, public chats, then words inside messages. */
    private void next(String q, int now) {
        if (now != generation || waiting.isEmpty()) {
            return;
        }
        final int account = waiting.remove(0);
        TLRPC.TL_contacts_search req = new TLRPC.TL_contacts_search();
        req.q = com.conuse.links.TelegramLinks.searchText(q);
        req.limit = 30;
        Tg.send(account, req, (response, error) -> {
            Found f = found.get(account);
            if (now != generation || f == null) {
                return;
            }
            if (response instanceof TLRPC.TL_contacts_found) {
                TLRPC.TL_contacts_found res = (TLRPC.TL_contacts_found) response;
                MessagesController mc = MessagesController.getInstance(account);
                mc.putUsers(res.users, false);
                mc.putChats(res.chats, false);
                MessagesStorage.getInstance(account).putUsersAndChats(res.users, res.chats, true, true);
                for (TLRPC.Peer peer : res.my_results) {
                    addChat(f.chats, account, find(res.users, res.chats, peer));
                }
                // not joined: offered once, for the open (or chosen) ID only
                if (account == home()) {
                    for (TLRPC.Peer peer : res.results) {
                        addChat(everywhere, account, find(res.users, res.chats, peer));
                    }
                }
                redraw();
            }
            messages(account, q, now);
        });
    }

    private void messages(int account, String q, int now) {
        if (q.length() < 3 || LINK.matcher(q).matches()) {
            done(account, q, now);
            return;
        }
        TLRPC.TL_messages_searchGlobal req = new TLRPC.TL_messages_searchGlobal();
        req.q = q;
        req.limit = 15;
        req.filter = new TLRPC.TL_inputMessagesFilterEmpty();
        req.offset_peer = new TLRPC.TL_inputPeerEmpty();
        Tg.send(account, req, (response, error) -> {
            Found f = found.get(account);
            if (now != generation || f == null) {
                return;
            }
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                MessagesStorage.getInstance(account).putUsersAndChats(res.users, res.chats, true, true);
                for (TLRPC.Message message : res.messages) {
                    long did = org.telegram.messenger.MessageObject.getDialogId(message);
                    TLRPC.Peer peer = message.peer_id;
                    TLObject object = DialogObject.isUserDialog(did) ? user(res.users, did) : find(res.users, res.chats, peer);
                    if (object == null) {
                        continue;
                    }
                    Hit hit = hit(account, object);
                    hit.messageId = message.id;
                    String text = TextUtils.isEmpty(message.message) ? L.t("Media", "Media") : message.message.replace('\n', ' ');
                    hit.line = LocaleController.stringForMessageListDate(message.date) + " · " + text;
                    f.messages.add(hit);
                }
            }
            done(account, q, now);
        });
    }

    private void done(int account, String q, int now) {
        Found f = found.get(account);
        if (f != null) {
            f.busy = false;
        }
        redraw();
        next(q, now);
    }

    private static TLRPC.User user(List<TLRPC.User> users, long id) {
        for (TLRPC.User u : users) {
            if (u.id == id) {
                return u;
            }
        }
        return null;
    }

    private static TLObject find(List<TLRPC.User> users, List<TLRPC.Chat> chats, TLRPC.Peer peer) {
        if (peer == null) {
            return null;
        }
        if (peer.user_id != 0) {
            return user(users, peer.user_id);
        }
        long id = peer.channel_id != 0 ? peer.channel_id : peer.chat_id;
        for (TLRPC.Chat c : chats) {
            if (c.id == id) {
                return c;
            }
        }
        return null;
    }

    private Hit hit(int account, TLObject object) {
        Hit hit = new Hit();
        hit.account = account;
        hit.peer = object;
        String username;
        String kind;
        if (object instanceof TLRPC.User) {
            TLRPC.User u = (TLRPC.User) object;
            hit.dialogId = u.id;
            hit.title = UserObject.isUserSelf(u) ? LocaleController.getString(R.string.SavedMessages) : UserObject.getUserName(u);
            username = UserObject.getPublicUsername(u);
            kind = u.bot ? "Bot" : L.t("Person", "व्यक्ति");
        } else {
            TLRPC.Chat c = (TLRPC.Chat) object;
            hit.dialogId = -c.id;
            hit.title = c.title;
            username = ChatObject.getPublicUsername(c);
            kind = ChatObject.isChannel(c) && !c.megagroup ? "Channel" : "Group";
        }
        hit.line = kind + (TextUtils.isEmpty(username) ? "" : " · @" + username);
        return hit;
    }

    private void addChat(Map<Long, Hit> into, int account, TLObject object) {
        if (object == null) {
            return;
        }
        Hit hit = hit(account, object);
        if (!into.containsKey(hit.dialogId)) {
            into.put(hit.dialogId, hit);
        }
    }

    private void redraw() {
        AndroidUtilities.cancelRunOnUIThread(draw);
        AndroidUtilities.runOnUIThread(draw, 150);
    }

    private void draw() {
        if (list == null || getParentActivity() == null) {
            return;
        }
        Context context = getParentActivity();
        list.removeAllViews();
        String q = query();
        if (only >= 0 && only != UserConfig.selectedAccount) {
            action(context, L.t("Switch to ", "इस ID पर जाएँ: ") + idName(only), () -> switchTo(only));
        }
        if (q.length() == 0) {
            note(context, L.t("Chats, bots, groups, channels and messages of every ID.",
                    "हर ID के chat, bot, group, channel और message।"));
            return;
        }
        if (LINK.matcher(q).matches()) {
            action(context, L.t("Open in ", "इसमें खोलें: ") + idName(home()) + " — " + q, () -> openLink(home(), q));
        }
        int shown = 0;
        boolean busy = false;
        for (Map.Entry<Integer, Found> entry : found.entrySet()) {
            Found f = entry.getValue();
            busy |= f.busy;
            if (!f.chats.isEmpty()) {
                header(context, idName(entry.getKey()));
                for (Hit hit : f.chats.values()) {
                    row(context, hit);
                    shown++;
                }
            }
        }
        // public chats nobody has joined
        boolean title = false;
        for (Hit hit : everywhere.values()) {
            boolean joined = false;
            for (Found f : found.values()) {
                joined |= f.chats.containsKey(hit.dialogId);
            }
            if (!joined) {
                if (!title) {
                    header(context, L.t("Public — opens in ", "Public — इसमें खुलेगा: ") + idName(home()));
                    title = true;
                }
                row(context, hit);
                shown++;
            }
        }
        for (Map.Entry<Integer, Found> entry : found.entrySet()) {
            if (!entry.getValue().messages.isEmpty()) {
                header(context, L.t("Messages — ", "Message — ") + idName(entry.getKey()));
                for (Hit hit : entry.getValue().messages) {
                    row(context, hit);
                    shown++;
                }
            }
        }
        if (busy) {
            note(context, L.t("Searching…", "खोज रहे हैं…"));
        } else if (shown == 0) {
            note(context, L.t("Nothing found.", "कुछ नहीं मिला।"));
        }
    }

    private void header(Context context, String text) {
        TextView view = Ui.header(context, text);
        list.addView(view, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private void note(Context context, String text) {
        list.addView(Ui.info(context, text), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private void action(Context context, String text, Runnable click) {
        View view = Ui.row(context, text, R.drawable.msg_openin, false, click);
        view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        list.addView(view, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private void row(Context context, Hit hit) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(8), dp(14), dp(8));
        row.setBackground(Theme.createSelectorWithBackgroundDrawable(
                Theme.getColor(Theme.key_windowBackgroundWhite), Theme.getColor(Theme.key_listSelector)));

        BackupImageView avatar = new BackupImageView(context);
        avatar.setRoundRadius(dp(22));
        AvatarDrawable drawable = new AvatarDrawable();
        drawable.setInfo(hit.account, hit.peer);
        avatar.getImageReceiver().setCurrentAccount(hit.account);
        avatar.setForUserOrChat(hit.peer, drawable);
        row.addView(avatar, LayoutHelper.createLinear(44, 44));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(line(context, hit.title, 16, Theme.key_windowBackgroundWhiteBlackText));
        texts.addView(line(context, hit.line, 13, Theme.key_windowBackgroundWhiteGrayText));
        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> open(hit));
        list.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private static TextView line(Context context, String text, int size, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setTextColor(Theme.getColor(color));
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private void switchTo(int account) {
        LaunchActivity activity = LaunchActivity.instance;
        if (activity != null) {
            AndroidUtilities.hideKeyboard(input);
            activity.switchToAccount(account, true);
        }
    }

    /** Runs {@code then} with the chat list of {@code account} in front. */
    private void in(int account, java.util.function.Consumer<BaseFragment> then) {
        AndroidUtilities.hideKeyboard(input);
        if (account == UserConfig.selectedAccount) {
            then.accept(this);
            return;
        }
        switchTo(account);
        AndroidUtilities.runOnUIThread(() -> {
            BaseFragment last = LaunchActivity.getLastFragment();
            if (last != null) {
                then.accept(last);
            }
        }, 350);
    }

    private void open(Hit hit) {
        in(hit.account, from -> {
            MessagesController mc = MessagesController.getInstance(hit.account);
            android.os.Bundle args = new android.os.Bundle();
            boolean forum = false;
            if (hit.peer instanceof TLRPC.User) {
                mc.putUser((TLRPC.User) hit.peer, true);
                args.putLong("user_id", hit.dialogId);
            } else {
                TLRPC.Chat chat = (TLRPC.Chat) hit.peer;
                mc.putChat(chat, true);
                args.putLong("chat_id", chat.id);
                forum = ChatObject.isForum(chat);
            }
            if (hit.messageId != 0) {
                args.putInt("message_id", hit.messageId);
            }
            if (forum && hit.messageId == 0) {
                from.presentFragment(new TopicsFragment(args));
            } else if (mc.checkCanOpenChat(args, from)) {
                from.presentFragment(new ChatActivity(args));
            }
        });
    }

    private void openLink(int account, String text) {
        String url = text.startsWith("@") ? "https://t.me/" + text.substring(1)
                : text.startsWith("tg:") || text.startsWith("http") ? text : "https://" + text;
        in(account, from -> {
            Context context = from.getParentActivity();
            if (context != null) {
                Browser.openUrl(context, url);
            }
        });
    }
}

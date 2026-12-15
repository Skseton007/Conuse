/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import android.os.Handler;
import android.os.Looper;

import com.conuse.ai.core.Consent;
import com.conuse.ai.core.ContentClassifier;
import com.conuse.ai.core.LanguageDetector;
import com.conuse.ai.core.MemoryWindow;
import com.conuse.ai.core.MessageCombiner;
import com.conuse.ai.core.PromptBuilder;
import com.conuse.ai.core.ReplyParser;
import com.conuse.ai.core.SpamTracker;
import com.conuse.ai.provider.AiKeys;
import com.conuse.ai.provider.ProviderClient;
import com.conuse.ai.provider.ProviderPool;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The auto-reply engine. Everything here runs on the UI thread except the AI call itself.
 *
 * Flow per chat: incoming messages are collected for 5 s (extended while more arrive) → local
 * checks (voice, media, abuse, spam, "are you a bot?") → typing indicator → one AI request with
 * instant key failover → one short combined reply (plus at most 2 shared posts) → memory update.
 * Anything the AI must not answer flags the chat for the owner instead ({@link NeedsYou}).
 */
public final class AiEngine {

    public enum Kind { TEXT, VOICE, MEDIA }

    public static final class Incoming {
        final int messageId;
        final String text;
        final Kind kind;

        public Incoming(int messageId, String text, Kind kind) {
            this.messageId = messageId;
            this.text = text == null ? "" : text;
            this.kind = kind;
        }
    }

    /** Max messages sent per reply: the answer plus shared posts. */
    public static final int MAX_MESSAGES = 3;
    private static final long TYPING_REPEAT_MS = 4000;

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final MessageCombiner<Incoming> combiner = new MessageCombiner<>();
    private static final SpamTracker spam = new SpamTracker();
    private static final Set<String> busy = new HashSet<>();
    private static final Runnable tick = AiEngine::tick;

    private AiEngine() {
    }

    private static String key(int account, long userId) {
        return AiSettings.chatKey(account, userId);
    }

    private static int accountOf(String key) {
        return Integer.parseInt(key.substring(0, key.indexOf(':')));
    }

    private static long userOf(String key) {
        return Long.parseLong(key.substring(key.indexOf(':') + 1));
    }

    /** Whether the engine may answer this chat right now (master, per-chat, block list, pause). */
    public static boolean mayReply(int account, long userId) {
        return AiSettings.isMasterOn()
                && AiSettings.isChatEnabled(account, userId)
                && !AiSettings.isBlocked(account, userId)
                && !AiSettings.isPaused(account, userId, System.currentTimeMillis());
    }

    /** A new incoming private message from an eligible user (filtered by {@link AiHooks}). */
    static void onIncoming(int account, long userId, Incoming msg) {
        if (!mayReply(account, userId)) {
            return;
        }
        String key = key(account, userId);
        long now = System.currentTimeMillis();
        if (spam.record(key, msg.kind == Kind.TEXT ? msg.text : "", now)) {
            combiner.cancel(key);
            if (!NeedsYou.isFlagged(account, userId) || NeedsYou.get(account, userId).reason != NeedsYou.Reason.SPAM) {
                NeedsYou.flag(account, userId, NeedsYou.Reason.SPAM, null);
            }
            return;
        }
        combiner.add(key, msg, now);
        schedule();
    }

    /** The owner wrote in this chat (here or on another device): stop and pause if the setting is on. */
    static void onOwnerMessage(int account, long userId) {
        String key = key(account, userId);
        combiner.cancel(key);
        if (AiSettings.pauseWhenOwnerReplies()) {
            AiSettings.pause(account, userId, System.currentTimeMillis());
        }
        NeedsYou.clear(account, userId);
    }

    /** Turns the whole engine on or off (and its foreground service). UI thread. */
    public static void setMaster(android.content.Context context, boolean on) {
        AiSettings.setMasterOn(on);
        if (!on) {
            stopAll();
        }
        AiService.refresh(context); // keep-alive may still need the service
    }

    /** Master switch turned off: drop everything waiting. */
    static void stopAll() {
        handler.removeCallbacks(tick);
        for (int a = 0; a < 64; a++) {
            combiner.cancelPrefix(a + ":");
        }
    }

    private static void schedule() {
        handler.removeCallbacks(tick);
        long next = combiner.nextDeadlineExcluding(busy);
        if (next == Long.MAX_VALUE) {
            return;
        }
        handler.postDelayed(tick, Math.max(0, next - System.currentTimeMillis()));
    }

    private static void tick() {
        long now = System.currentTimeMillis();
        for (String key : combiner.dueKeys(now)) {
            if (busy.contains(key)) {
                continue; // previous reply still being prepared; picked up when it finishes
            }
            process(key, combiner.take(key));
        }
        long next = combiner.nextDeadlineExcluding(busy);
        if (next != Long.MAX_VALUE) {
            handler.postDelayed(tick, Math.max(500, next - System.currentTimeMillis()));
        }
    }

    private static void process(String key, List<Incoming> items) {
        int account = accountOf(key);
        long userId = userOf(key);
        if (items.isEmpty() || !mayReply(account, userId)) {
            return;
        }
        boolean voice = false;
        boolean media = false;
        List<String> texts = new ArrayList<>();
        for (Incoming m : items) {
            if (m.kind == Kind.VOICE) {
                voice = true;
            } else if (m.kind == Kind.MEDIA) {
                media = true;
                texts.add(m.text.isEmpty() ? "[sent a photo or file]" : "[sent a photo or file] " + m.text);
            } else if (!m.text.trim().isEmpty()) {
                texts.add(m.text);
            }
        }
        if (voice) {
            NeedsYou.flag(account, userId, NeedsYou.Reason.VOICE, null);
            return;
        }
        if (media && AiSettings.flagMedia()) {
            NeedsYou.flag(account, userId, NeedsYou.Reason.MEDIA, null);
            return;
        }
        if (texts.isEmpty()) {
            return;
        }
        String combined = join(texts);
        if (ContentClassifier.isAbusive(combined)) {
            NeedsYou.flag(account, userId, NeedsYou.Reason.ABUSE, null);
            return;
        }
        if (AiSettings.botHonesty() && ContentClassifier.isBotQuestion(combined)) {
            answerBotQuestion(account, userId, key, combined);
            return;
        }
        // Consent first: nothing from this chat reaches an AI before the person said YES (Telegram API Terms 1.5)
        int consent = AiConsent.state(account, userId);
        if (consent != Consent.YES) {
            handleConsent(account, userId, combined, consent);
            return;
        }
        if (Consent.parse(combined) == Consent.STOP) {
            AiConsent.set(account, userId, Consent.NO);
            TelegramBridge.sendText(account, userId, AiConsent.stopLine());
            NeedsYou.flag(account, userId, NeedsYou.Reason.NO_CONSENT, "Sent STOP AI");
            return;
        }
        askAi(account, userId, key, texts, combined);
    }

    /**
     * No YES yet. First message: the consent question (a fixed text, no AI), the message waits on the
     * phone and the chat goes to "Needs you". Then YES answers the waiting messages with the AI; NO
     * leaves the chat to the owner.
     */
    private static void handleConsent(int account, long userId, String combined, int state) {
        int answer = Consent.parse(combined);
        if (state == Consent.NONE) {
            TelegramBridge.sendText(account, userId, AiConsent.text());
            AiConsent.set(account, userId, AiConsent.ASKED);
            AiConsent.addPending(account, userId, combined);
            NeedsYou.flag(account, userId, NeedsYou.Reason.CONSENT_WAIT, combined);
            return;
        }
        if (answer == Consent.YES) {
            String pending = state == AiConsent.ASKED ? AiConsent.takePending(account, userId) : "";
            AiConsent.set(account, userId, Consent.YES);
            NeedsYou.clear(account, userId);
            if (!pending.trim().isEmpty() && mayReply(account, userId)) {
                List<String> texts = new ArrayList<>();
                texts.add(pending);
                askAi(account, userId, key(account, userId), texts, pending);
            }
            return;
        }
        if (answer == Consent.NO || answer == Consent.STOP) {
            if (state != Consent.NO) {
                AiConsent.set(account, userId, Consent.NO);
                TelegramBridge.sendText(account, userId, AiConsent.noLine());
            }
            NeedsYou.flag(account, userId, NeedsYou.Reason.NO_CONSENT, combined);
            return;
        }
        if (state == AiConsent.ASKED) {
            AiConsent.addPending(account, userId, combined);
            NeedsYou.flag(account, userId, NeedsYou.Reason.CONSENT_WAIT, combined);
        } else {
            NeedsYou.flag(account, userId, NeedsYou.Reason.NO_CONSENT, combined);
        }
    }

    /** The person allowed AI replies: the AI writes the answer. Only the minimum text is sent. */
    private static void askAi(int account, long userId, String key, List<String> texts, String combined) {
        if (!AiKeys.hasUsableKey()) {
            NeedsYou.flag(account, userId, NeedsYou.Reason.PROVIDERS_FAILED, "No AI key added or enabled");
            return;
        }

        long now = System.currentTimeMillis();
        LanguageDetector.Lang lang = LanguageDetector.detect(combined);
        List<AiSettings.Knowledge> knowledge = usableKnowledge(account);
        List<String> topics = new ArrayList<>();
        for (AiSettings.Knowledge k : knowledge) {
            topics.add(k.topic);
        }
        ProviderClient.Request req = new ProviderClient.Request();
        req.system = PromptBuilder.system(AiSettings.instructions(), AiSettings.examples(), topics,
                AiSettings.paymentPeer(account) != 0, lang);
        // minimum text: the last 3 questions/answers of the past hour + the new message(s); no names;
        // e-mails, phone and card/account numbers blanked out
        for (MemoryWindow.Turn t : ConversationMemory.visible(key, now)) {
            req.messages.add(new ProviderClient.Message(true, PromptBuilder.userTurn(java.util.Collections.singletonList(Consent.redact(t.question)))));
            req.messages.add(new ProviderClient.Message(false, Consent.redact(t.answer)));
        }
        List<String> sendTexts = new ArrayList<>();
        for (String t : texts) {
            sendTexts.add(Consent.redact(t));
        }
        req.messages.add(new ProviderClient.Message(true, PromptBuilder.userTurn(sendTexts)));

        busy.add(key);
        Runnable typing = new Runnable() {
            @Override
            public void run() {
                if (busy.contains(key)) {
                    TelegramBridge.sendTyping(account, userId);
                    handler.postDelayed(this, TYPING_REPEAT_MS);
                }
            }
        };
        typing.run();
        ProviderPool.EXECUTOR.execute(() -> {
            ProviderPool.Outcome out = ProviderPool.complete(req, true);
            AndroidUtilities.runOnUIThread(() -> {
                handler.removeCallbacks(typing);
                boolean keepBusy = false;
                try {
                    keepBusy = onAiResult(account, userId, key, combined, lang, knowledge, out);
                } finally {
                    if (!keepBusy) {
                        busy.remove(key);
                        schedule();
                    }
                }
            });
        });
    }

    /** Returns true while an async Telegram step (payment fetch) still owns {@code busy} for {@code key}. */
    private static boolean onAiResult(int account, long userId, String key, String question, LanguageDetector.Lang lang,
                                      List<AiSettings.Knowledge> knowledge, ProviderPool.Outcome out) {
        if (!out.ok) {
            NeedsYou.flag(account, userId, NeedsYou.Reason.PROVIDERS_FAILED, out.lastError());
            return false;
        }
        if (!mayReply(account, userId)) {
            return false; // owner took over (or switched off) while the AI was thinking
        }
        ReplyParser.Parsed p = ReplyParser.parse(out.result.text);
        if (p.abuse) {
            NeedsYou.flag(account, userId, NeedsYou.Reason.ABUSE, null);
            return false;
        }
        if (p.botQuestion) {
            if (AiSettings.botHonesty()) {
                answerBotQuestion(account, userId, key, question);
            } else {
                NeedsYou.flag(account, userId, NeedsYou.Reason.BOT_QUESTION, null);
            }
            return false;
        }
        String text = p.text;
        if (p.unknown) {
            String check = checkLine(lang);
            String clean = ReplyParser.fillPayment(text, null);
            String reply = clean.isEmpty() ? check : clean + "\n\n" + check;
            send(account, userId, key, question, reply);
            NeedsYou.flag(account, userId, NeedsYou.Reason.UNKNOWN, question);
            return false;
        }
        List<AiSettings.Knowledge> shares = new ArrayList<>();
        for (int n : p.shares) {
            if (n >= 1 && n <= knowledge.size() && shares.size() < MAX_MESSAGES - 1) {
                shares.add(knowledge.get(n - 1));
            }
        }
        if (p.payment) {
            long peer = AiSettings.paymentPeer(account);
            if (peer == 0) {
                String reply = ReplyParser.fillPayment(text, null);
                send(account, userId, key, question, reply.isEmpty() ? checkLine(lang) : reply + "\n\n" + checkLine(lang));
                NeedsYou.flag(account, userId, NeedsYou.Reason.PAYMENT_MISSING, null);
                return false;
            }
            TelegramBridge.fetchMessage(account, peer, AiSettings.paymentMessageId(account), msg -> {
                try {
                    if (!mayReply(account, userId)) {
                        return;
                    }
                    if (msg == null) {
                        String reply = ReplyParser.fillPayment(text, null);
                        send(account, userId, key, question, reply.isEmpty() ? checkLine(lang) : reply + "\n\n" + checkLine(lang));
                        NeedsYou.flag(account, userId, NeedsYou.Reason.PAYMENT_MISSING, "Could not read the payment message");
                        return;
                    }
                    boolean hasMedia = msg.media != null && !(msg.media instanceof TLRPC.TL_messageMediaEmpty)
                            && !(msg.media instanceof TLRPC.TL_messageMediaWebPage);
                    if (hasMedia) {
                        // QR code / photo: send the text, then a copy of the payment post itself
                        send(account, userId, key, question, ReplyParser.fillPayment(text, null));
                        TelegramBridge.copyMessage(account, peer, msg.id, userId, err -> {
                            if (err != null) {
                                NeedsYou.flag(account, userId, NeedsYou.Reason.PAYMENT_MISSING, err);
                            }
                        });
                        sendShares(account, userId, shares, MAX_MESSAGES - 2);
                    } else if (msg.message == null || msg.message.trim().isEmpty()) {
                        String reply = ReplyParser.fillPayment(text, null);
                        send(account, userId, key, question, reply.isEmpty() ? checkLine(lang) : reply + "\n\n" + checkLine(lang));
                        NeedsYou.flag(account, userId, NeedsYou.Reason.PAYMENT_MISSING, "Payment message has no text");
                    } else {
                        send(account, userId, key, question, ReplyParser.fillPayment(text, msg.message));
                        sendShares(account, userId, shares, MAX_MESSAGES - 1);
                    }
                } finally {
                    busy.remove(key);
                    schedule();
                }
            });
            return true;
        }
        send(account, userId, key, question, ReplyParser.fillPayment(text, null));
        sendShares(account, userId, shares, MAX_MESSAGES - 1);
        return false;
    }

    private static void sendShares(int account, long userId, List<AiSettings.Knowledge> shares, int limit) {
        Set<Long> allowed = AiSettings.allowedChannels(account);
        int sent = 0;
        for (AiSettings.Knowledge k : shares) {
            if (sent >= limit) {
                break;
            }
            if (!allowed.contains(k.channelId)) {
                continue; // only channels the owner explicitly allowed
            }
            sent++;
            TelegramBridge.copyMessage(account, -k.channelId, k.messageId, userId, err -> {
                if (err != null) {
                    NeedsYou.flag(account, userId, NeedsYou.Reason.SHARE_FAILED, k.topic + ": " + err);
                }
            });
        }
    }

    private static void send(int account, long userId, String key, String question, String reply) {
        if (reply == null || reply.trim().isEmpty()) {
            return;
        }
        TelegramBridge.sendText(account, userId, reply);
        ConversationMemory.add(key, question, reply, System.currentTimeMillis());
        NewUsers.recordReply(account, userId, reply);
    }

    private static void answerBotQuestion(int account, long userId, String key, String question) {
        send(account, userId, key, question, AiSettings.botLine());
        NeedsYou.flag(account, userId, NeedsYou.Reason.BOT_QUESTION, question);
    }

    private static List<AiSettings.Knowledge> usableKnowledge(int account) {
        Set<Long> allowed = AiSettings.allowedChannels(account);
        List<AiSettings.Knowledge> out = new ArrayList<>();
        for (AiSettings.Knowledge k : AiSettings.knowledge(account)) {
            if (allowed.contains(k.channelId) && !k.topic.trim().isEmpty()) {
                out.add(k);
            }
        }
        return out;
    }

    /** The short "let me check" line, in the user's language. */
    public static String checkLine(LanguageDetector.Lang lang) {
        switch (lang) {
            case HINDI:
                return "हम चेक करके आपको बताते हैं।";
            case HINGLISH:
                return "Hum check karke aapko batate hain.";
            default:
                return "Let me check and get back to you.";
        }
    }

    private static String join(List<String> texts) {
        StringBuilder sb = new StringBuilder();
        for (String t : texts) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t.trim());
        }
        return sb.toString();
    }
}

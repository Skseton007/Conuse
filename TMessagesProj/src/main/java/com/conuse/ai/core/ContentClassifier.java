/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Local checks that run before any AI call: abusive words / threats, and "are you a bot?"
 * questions. The AI can flag subtler cases itself with tags (see {@link ReplyParser}).
 */
public final class ContentClassifier {

    private static final Set<String> ABUSIVE_WORDS = new HashSet<>(Arrays.asList(
            "fuck", "fucking", "fucker", "motherfucker", "bitch", "bastard", "asshole", "cunt", "whore", "slut",
            "madarchod", "maderchod", "bhenchod", "behenchod", "bhenchodd", "chutiya", "chutiye",
            "chutia", "gandu", "gaandu", "harami", "haramkhor", "randi", "bhosdi", "bhosdike", "bhosadike",
            "lavde", "lawde", "lauda", "lodu", "lund", "kamina", "kamine"));

    private static final List<String> ABUSIVE_DEVANAGARI = Arrays.asList(
            "मादरचोद", "बहनचोद", "भेनचोद", "चूतिया", "चुतिया", "गांडू", "गांडु", "हरामी", "रंडी", "भोसड़ी",
            "भोसडी", "लौड़ा", "कमीना", "मार दूंगा", "मार डालूंगा", "जान से मार");

    private static final Pattern THREAT = Pattern.compile(
            "\\b(i('| wi)ll|i am going to|gonna) (kill|murder|hurt|beat|rape|find) (you|u)\\b"
                    + "|\\b(kill|murder) (you|u)\\b"
                    + "|\\b(maar|mar) (dunga|dungi|denge|daalunga|dalunga|daalenge)\\b"
                    + "|\\bjaan se maar\\b|\\bdekh lunga\\b|\\bthok dunga\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern BOT_QUESTION = Pattern.compile(
            "\\b(are|r) (you|u) (a |an )?(bot|robot|ai|machine|chat ?bot|chatgpt|gpt|automated|auto ?reply|human|real person|real human)\\b"
                    + "|\\bis (this|it) (a |an )?(bot|robot|ai|chat ?bot|automated|auto ?reply)\\b"
                    + "|\\b(am i|i am|i'm) (talking|chatting|speaking) (to|with) (a |an )?(bot|robot|ai|machine|human|real person)\\b"
                    + "|\\b(tum|aap|ap|tu|ye|yeh) (bot|robot|ai|chat ?bot) (ho|hai|hain)\\b"
                    + "|\\b(bot|robot|chat ?bot|insaan|insan) (ho|hai|hain) kya\\b"
                    + "|\\bkya (tum|aap|ap|tu|ye|yeh) (bot|robot|ai|chat ?bot|insaan|insan|human|real)\\b"
                    + "|\\b(real|asli) (insaan|insan|person|human) (ho|hai|hain)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final List<String> BOT_QUESTION_DEVANAGARI = Arrays.asList(
            "बॉट", "बोट हो", "रोबोट", "क्या आप इंसान", "क्या तुम इंसान", "आप एआई", "तुम एआई", "मशीन हो");

    private ContentClassifier() {
    }

    public static boolean isAbusive(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (String w : ABUSIVE_DEVANAGARI) {
            if (text.contains(w)) {
                return true;
            }
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String word : lower.split("[^a-z]+")) {
            if (ABUSIVE_WORDS.contains(word)) {
                return true;
            }
        }
        return THREAT.matcher(lower).find();
    }

    public static boolean isBotQuestion(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (String w : BOT_QUESTION_DEVANAGARI) {
            if (text.contains(w)) {
                return true;
            }
        }
        return BOT_QUESTION.matcher(text.toLowerCase(Locale.ROOT)).find();
    }
}

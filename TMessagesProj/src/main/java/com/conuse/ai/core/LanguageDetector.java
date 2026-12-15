/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Picks the reply language from the message text only (Telegram does not tell us the country).
 * Devanagari script → Hindi; Hindi written in Roman letters → Hinglish; anything else or unclear
 * → English.
 */
public final class LanguageDetector {

    public enum Lang { HINDI, HINGLISH, ENGLISH }

    /** Roman-script words that are almost never English. */
    private static final Set<String> STRONG = new HashSet<>(Arrays.asList(
            "hai", "hain", "kya", "kyu", "kyun", "kyon", "kaise", "kaisa", "kaisi", "kab", "kahan", "kaha",
            "kitna", "kitne", "kitni", "nahi", "nahin", "nhi", "haan", "mujhe", "mujhko", "mera", "meri", "mere",
            "aap", "aapka", "aapki", "aapke", "apka", "apki", "apke", "tum", "tumhara", "tera", "teri", "karo",
            "karna", "karni", "karte", "karta", "karti", "kariye", "kijiye", "chahiye", "batao", "bataiye",
            "bataye", "bhai", "bhaiya", "yaar", "accha", "acha", "achha", "theek", "thik", "hoga", "hogi",
            "honge", "raha", "rahi", "rahe", "wala", "wali", "wale", "sakta", "sakti", "sakte", "liye",
            "matlab", "abhi", "aaj", "paisa", "paise", "kaam", "samajh", "hoon", "hu", "mein", "bhi", "toh",
            "dijiye", "milega", "milegi", "chalega", "kuch", "koi", "sab", "agar", "lekin", "par",
            "aur", "bahut", "bohot", "jaldi", "pehle", "baad", "wahi", "yahi", "kaun", "kis", "kisko",
            "hamara", "hamare", "humko", "hume", "humein", "maine", "tune", "unka", "unki", "uska", "uski",
            "namaste", "namaskar", "shukriya", "dhanyawad", "ji", "haanji", "nahiji", "bolo", "boliye",
            "dekho", "dekhiye", "samjha", "samjhao", "padhai"));

    /** Short Hindi words that also look like English words or abbreviations. */
    private static final Set<String> WEAK = new HashSet<>(Arrays.asList(
            "ka", "ki", "ke", "ko", "se", "ho", "na", "ye", "yeh", "wo", "woh", "to", "me", "hi", "ab", "jo"));

    /** Common English function words. */
    private static final Set<String> ENGLISH = new HashSet<>(Arrays.asList(
            "the", "is", "are", "was", "were", "what", "how", "when", "where", "why", "who", "which",
            "you", "your", "please", "can", "could", "would", "should", "do", "does", "did", "i", "my",
            "we", "our", "this", "that", "with", "for", "from", "have", "has", "will", "about", "of",
            "and", "an", "a", "it", "in", "on", "at", "there", "thanks", "thank", "hello", "want", "need"));

    private LanguageDetector() {
    }

    public static Lang detect(String text) {
        if (text == null) {
            return Lang.ENGLISH;
        }
        int devanagari = 0;
        int latin = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) {
                devanagari++;
            } else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                latin++;
            }
        }
        if (devanagari > 0 && devanagari * 10 >= (devanagari + latin) * 3) {
            return Lang.HINDI;
        }
        if (latin == 0) {
            return Lang.ENGLISH;
        }
        String[] words = text.toLowerCase(Locale.ROOT).split("[^a-z]+");
        int hindi = 0;
        int english = 0;
        int strong = 0;
        for (String w : words) {
            if (w.isEmpty()) {
                continue;
            }
            if (STRONG.contains(w)) {
                hindi += 2;
                strong++;
            } else if (WEAK.contains(w)) {
                hindi += 1;
            } else if (ENGLISH.contains(w)) {
                english += 1;
            }
        }
        if (strong > 0 && hindi >= 2 && hindi >= english) {
            return Lang.HINGLISH;
        }
        return Lang.ENGLISH;
    }
}

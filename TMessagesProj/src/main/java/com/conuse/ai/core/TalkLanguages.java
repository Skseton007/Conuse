/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.core;

import java.util.Locale;

/**
 * Languages for talking with the AI by voice (2026-12-11): the phone's speech recognizer listens in the
 * chosen language, the AI answers in it, and text-to-speech reads the answer with that language's voice.
 * Pure Java, unit-tested.
 */
public final class TalkLanguages {

    /** One language: BCP-47 tag, name in its own script (shown), English name (told to the AI). */
    public static final class Lang {
        public final String tag;
        public final String nativeName;
        public final String englishName;
        /** Uses Latin letters (then a Latin answer is read by this voice too). */
        public final boolean latin;

        Lang(String tag, String nativeName, String englishName, boolean latin) {
            this.tag = tag;
            this.nativeName = nativeName;
            this.englishName = englishName;
            this.latin = latin;
        }

        public String label() {
            return nativeName.equals(englishName) ? nativeName : nativeName + " · " + englishName;
        }
    }

    public static final Lang[] ALL = {
            new Lang("bn-BD", "বাংলা (বাংলাদেশ)", "Bengali (Bangladesh)", false),
            new Lang("bn-IN", "বাংলা (ভারত)", "Bengali (India)", false),
            new Lang("hi-IN", "हिन्दी", "Hindi", false),
            new Lang("en-IN", "English / Hinglish (India)", "English or Hinglish (India)", true),
            new Lang("en-US", "English (US)", "English (US)", true),
            new Lang("en-GB", "English (UK)", "English (UK)", true),
            new Lang("ur-PK", "اردو", "Urdu", false),
            new Lang("ar-SA", "العربية", "Arabic", false),
            new Lang("ta-IN", "தமிழ்", "Tamil", false),
            new Lang("te-IN", "తెలుగు", "Telugu", false),
            new Lang("mr-IN", "मराठी", "Marathi", false),
            new Lang("gu-IN", "ગુજરાતી", "Gujarati", false),
            new Lang("kn-IN", "ಕನ್ನಡ", "Kannada", false),
            new Lang("ml-IN", "മലയാളം", "Malayalam", false),
            new Lang("pa-IN", "ਪੰਜਾਬੀ", "Punjabi", false),
            new Lang("ne-NP", "नेपाली", "Nepali", false),
            new Lang("fa-IR", "فارسی", "Persian", false),
            new Lang("tr-TR", "Türkçe", "Turkish", true),
            new Lang("id-ID", "Bahasa Indonesia", "Indonesian", true),
            new Lang("ms-MY", "Bahasa Melayu", "Malay", true),
            new Lang("es-ES", "Español", "Spanish", true),
            new Lang("fr-FR", "Français", "French", true),
            new Lang("de-DE", "Deutsch", "German", true),
            new Lang("it-IT", "Italiano", "Italian", true),
            new Lang("pt-BR", "Português (Brasil)", "Portuguese (Brazil)", true),
            new Lang("ru-RU", "Русский", "Russian", false),
            new Lang("vi-VN", "Tiếng Việt", "Vietnamese", true),
            new Lang("th-TH", "ไทย", "Thai", false),
            new Lang("zh-CN", "中文 (普通话)", "Chinese (Mandarin)", false),
            new Lang("ja-JP", "日本語", "Japanese", false),
            new Lang("ko-KR", "한국어", "Korean", false),
    };

    private static final String FALLBACK = "en-IN";

    private TalkLanguages() {
    }

    /** The language with this tag; unknown or empty = the phone's language if listed, else English (India). */
    public static Lang find(String tag, Locale phone) {
        if (tag != null && !tag.isEmpty()) {
            for (Lang l : ALL) {
                if (l.tag.equalsIgnoreCase(tag)) {
                    return l;
                }
            }
        }
        if (phone != null) {
            String exact = phone.getLanguage() + "-" + phone.getCountry();
            for (Lang l : ALL) {
                if (l.tag.equalsIgnoreCase(exact)) {
                    return l;
                }
            }
            if (!"en".equals(phone.getLanguage())) {
                for (Lang l : ALL) {
                    if (l.tag.startsWith(phone.getLanguage() + "-")) {
                        return l;
                    }
                }
            }
        }
        return byTag(FALLBACK);
    }

    public static int indexOf(Lang lang) {
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i] == lang) {
                return i;
            }
        }
        return 0;
    }

    /**
     * Voice for reading {@code text}: the chosen language, except when the answer is mostly Latin letters
     * and the chosen language is not written in Latin (Hinglish, an English word list…) — then English (India),
     * and when a Latin-script language was chosen but the answer is mostly Devanagari — then Hindi.
     */
    public static String voiceTag(String text, Lang chosen) {
        int latin = 0;
        int devanagari = 0;
        int letters = 0;
        if (text != null) {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (!Character.isLetter(c)) {
                    continue;
                }
                letters++;
                if (c < 0x0250) {
                    latin++;
                } else if (c >= 0x0900 && c <= 0x097F) {
                    devanagari++;
                }
            }
        }
        if (letters == 0) {
            return chosen.tag;
        }
        if (!chosen.latin && latin * 10 >= letters * 7) {
            return FALLBACK;
        }
        if (chosen.latin && devanagari * 2 > letters) {
            return "hi-IN";
        }
        return chosen.tag;
    }

    private static Lang byTag(String tag) {
        for (Lang l : ALL) {
            if (l.tag.equals(tag)) {
                return l;
            }
        }
        return ALL[0];
    }
}

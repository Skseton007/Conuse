package com.conuse.ai;

import static com.conuse.ai.core.LanguageDetector.Lang.ENGLISH;
import static com.conuse.ai.core.LanguageDetector.Lang.HINDI;
import static com.conuse.ai.core.LanguageDetector.Lang.HINGLISH;
import static org.junit.Assert.assertEquals;

import com.conuse.ai.core.LanguageDetector;

import org.junit.Test;

public class LanguageDetectorTest {

    @Test
    public void devanagariIsHindi() {
        assertEquals(HINDI, LanguageDetector.detect("नमस्ते, कोर्स की फीस क्या है?"));
        assertEquals(HINDI, LanguageDetector.detect("मुझे course के बारे में बताइए"));
    }

    @Test
    public void romanHindiIsHinglish() {
        assertEquals(HINGLISH, LanguageDetector.detect("Course ka price kya hai?"));
        assertEquals(HINGLISH, LanguageDetector.detect("bhai kab start hoga"));
        assertEquals(HINGLISH, LanguageDetector.detect("Hello sir, mujhe course chahiye"));
        assertEquals(HINGLISH, LanguageDetector.detect("aap kaise ho"));
        assertEquals(HINGLISH, LanguageDetector.detect("FEES KITNI HAI"));
    }

    @Test
    public void englishStaysEnglish() {
        assertEquals(ENGLISH, LanguageDetector.detect("What is the price of the course?"));
        assertEquals(ENGLISH, LanguageDetector.detect("Hi, how are you?"));
        assertEquals(ENGLISH, LanguageDetector.detect("Can I pay to my bank account? Is there a demo?"));
        assertEquals(ENGLISH, LanguageDetector.detect("Hi me too"));
    }

    @Test
    public void unclearIsEnglish() {
        assertEquals(ENGLISH, LanguageDetector.detect("ok"));
        assertEquals(ENGLISH, LanguageDetector.detect("👍"));
        assertEquals(ENGLISH, LanguageDetector.detect("123"));
        assertEquals(ENGLISH, LanguageDetector.detect(""));
        assertEquals(ENGLISH, LanguageDetector.detect(null));
    }
}

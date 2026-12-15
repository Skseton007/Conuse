/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.core.TalkLanguages;

import org.junit.Test;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class TalkLanguagesTest {

    @Test
    public void findsByTagAndFallsBack() {
        assertEquals("bn-BD", TalkLanguages.find("bn-BD", Locale.US).tag);
        assertEquals("bn-BD", TalkLanguages.find("BN-bd", null).tag);
        assertEquals("ur-PK", TalkLanguages.find("", new Locale("ur", "PK")).tag);
        assertEquals("bn-BD", TalkLanguages.find(null, new Locale("bn", "XX")).tag);
        assertEquals("en-US", TalkLanguages.find(null, Locale.US).tag);
        assertEquals("en-IN", TalkLanguages.find("xx-YY", new Locale("en", "AU")).tag);
    }

    @Test
    public void tagsAreUnique() {
        Set<String> tags = new HashSet<>();
        for (TalkLanguages.Lang l : TalkLanguages.ALL) {
            assertTrue(l.tag, tags.add(l.tag));
        }
    }

    @Test
    public void voiceFollowsTheAnswersScript() {
        TalkLanguages.Lang bangla = TalkLanguages.find("bn-BD", null);
        TalkLanguages.Lang hindi = TalkLanguages.find("hi-IN", null);
        TalkLanguages.Lang english = TalkLanguages.find("en-US", null);
        assertEquals("bn-BD", TalkLanguages.voiceTag("আপনার নাম কী? Save করব?", bangla));
        assertEquals("en-IN", TalkLanguages.voiceTag("Haan, aapka naam Seton hai. Save kar dun?", hindi));
        assertEquals("hi-IN", TalkLanguages.voiceTag("हाँ, आपका नाम सेटन है।", hindi));
        assertEquals("hi-IN", TalkLanguages.voiceTag("हाँ, आपका नाम सेटन है।", english));
        assertEquals("en-US", TalkLanguages.voiceTag("Yes, your name is Seton.", english));
        assertEquals("bn-BD", TalkLanguages.voiceTag("123 ...", bangla));
    }

    @Test
    public void systemPromptNamesTheLanguage() {
        assertEquals(InstructionsChat.SYSTEM, InstructionsChat.systemFor(null));
        assertTrue(InstructionsChat.systemFor("Bengali (Bangladesh)").contains("TALK in Bengali (Bangladesh)"));
    }
}

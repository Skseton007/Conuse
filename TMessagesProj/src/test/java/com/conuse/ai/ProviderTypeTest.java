package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.provider.ProviderClient;
import com.conuse.ai.provider.ProviderType;

import org.junit.Test;

import java.util.Arrays;

public class ProviderTypeTest {

    @Test
    public void groqUrlSavedAsCustomIsRecognisedAsGroq() {
        assertEquals(ProviderType.GROQ, ProviderType.fromBaseUrl("https://api.groq.com/openai/v1"));
        assertEquals(ProviderType.GROQ, ProviderType.fromBaseUrl(" https://api.groq.com/openai/v1/ "));
        assertEquals(ProviderType.GROQ, ProviderType.fromBaseUrl("https://api.groq.com/openai/v1/chat/completions"));
        assertEquals(ProviderType.DEEPSEEK, ProviderType.fromBaseUrl("https://api.deepseek.com/v1"));
        assertEquals(ProviderType.FREEMODEL, ProviderType.fromBaseUrl("https://freemodel.in/v1"));
        assertEquals(ProviderType.FREEMODEL, ProviderType.fromBaseUrl("https://freemodel.in/v1/chat/completions"));
    }

    @Test
    public void unknownUrlStaysCustom() {
        assertNull(ProviderType.fromBaseUrl("http://192.168.1.5:11434/v1"));
        assertNull(ProviderType.fromBaseUrl(""));
        assertNull(ProviderType.fromBaseUrl(null));
    }

    @Test
    public void everyNamedProviderHasAUrlAndOnlyClaudeAndGeminiUseTheirOwnApi() {
        for (ProviderType t : ProviderType.values()) {
            if (t != ProviderType.CUSTOM) {
                assertTrue(t.name(), t.defaultBaseUrl.startsWith("https://"));
                assertEquals(t, ProviderType.fromBaseUrl(t.defaultBaseUrl));
            }
        }
        assertFalse(ProviderType.CLAUDE.isOpenAiCompatible());
        assertFalse(ProviderType.GEMINI.isOpenAiCompatible());
        assertTrue(ProviderType.GROQ.isOpenAiCompatible());
    }

    @Test
    public void parseModelListHandlesObjectArrayAndGeminiFormats() throws Exception {
        assertEquals(Arrays.asList("claude-haiku-5.5", "gpt-6-luna"),
                ProviderClient.parseModelList(ProviderType.FREEMODEL,
                        "{\"data\":[{\"id\":\"claude-haiku-5.5\"},{\"id\":\"gpt-6-luna\"}]}"));
        assertEquals(Arrays.asList("meta-llama/Llama-3.3-70B", "Qwen/Qwen2.5-72B"),
                ProviderClient.parseModelList(ProviderType.TOGETHER,
                        "[{\"id\":\"meta-llama/Llama-3.3-70B\"},{\"id\":\"Qwen/Qwen2.5-72B\"}]"));
        assertEquals(Arrays.asList("gemini-2.5-flash"),
                ProviderClient.parseModelList(ProviderType.GEMINI,
                        "{\"models\":[{\"name\":\"models/gemini-2.5-flash\",\"supportedGenerationMethods\":[\"generateContent\"]},{\"name\":\"models/embedding-001\",\"supportedGenerationMethods\":[\"embedContent\"]}]}"));
    }
}

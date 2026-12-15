package com.conuse.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.conuse.ai.provider.ModelPicker;
import com.conuse.ai.provider.ProviderType;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class ModelPickerTest {

    @Test
    public void groqPicksAChatModelAndSkipsSpeechAndGuardModels() {
        assertEquals("llama-3.3-70b-versatile", ModelPicker.pick(ProviderType.GROQ, Arrays.asList(
                "whisper-large-v3", "playai-tts", "meta-llama/llama-guard-4-12b", "llama-3.1-8b-instant", "llama-3.3-70b-versatile")));
        // the versatile model is gone: next best is used
        assertEquals("openai/gpt-oss-120b", ModelPicker.pick(ProviderType.GROQ, Arrays.asList(
                "whisper-large-v3", "llama-3.1-8b-instant", "openai/gpt-oss-120b", "openai/gpt-oss-20b")));
    }

    @Test
    public void newestVersionWinsInsideAGroup() {
        assertEquals("claude-haiku-4-5", ModelPicker.pick(ProviderType.CLAUDE, Arrays.asList(
                "claude-3-5-haiku-20241022", "claude-haiku-4-5", "claude-sonnet-4-5")));
        assertEquals("gemini-2.5-flash", ModelPicker.pick(ProviderType.GEMINI, Arrays.asList(
                "gemini-2.0-flash", "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-flash-image", "gemini-2.5-pro", "text-embedding-004")));
    }

    @Test
    public void stableModelsBeatPreviews() {
        assertEquals("gpt-4o-mini", ModelPicker.pick(ProviderType.OPENAI, Arrays.asList(
                "gpt-4o-mini-search-preview", "gpt-4o-mini-tts", "gpt-4o-mini", "gpt-4o-mini-2024-07-18", "dall-e-3")));
        assertEquals("deepseek-chat", ModelPicker.pick(ProviderType.DEEPSEEK, Arrays.asList("deepseek-reasoner", "deepseek-chat")));
        assertEquals("gpt-6-luna", ModelPicker.pick(ProviderType.FREEMODEL, Arrays.asList(
                "claude-haiku-5.5", "gpt-6.2-astra", "gpt-6-luna", "glm-5.3-flash", "deepseek-v4.1-flash-1017")));
        assertEquals("deepseek-v4.1-flash-1017", ModelPicker.pick(ProviderType.FREEMODEL, Arrays.asList(
                "claude-haiku-5.5", "glm-5.3-flash", "deepseek-v4.1-flash-1017")));
    }

    @Test
    public void unknownListsStillGiveSomethingUsable() {
        assertEquals("my-model", ModelPicker.pick(ProviderType.CUSTOM, Arrays.asList("text-embedding-3-small", "my-model")));
        assertNull(ModelPicker.pick(ProviderType.CUSTOM, Arrays.asList("whisper-1", "text-embedding-3-small")));
        assertNull(ModelPicker.pick(ProviderType.GROQ, Collections.emptyList()));
    }

    @Test
    public void builtInFallbackAndModelErrors() {
        assertEquals("llama-3.3-70b-versatile", ModelPicker.fallback(ProviderType.GROQ));
        assertTrue(ModelPicker.isModelError("HTTP 404: The model `llama-3.3-70b-versatile` does not exist or you do not have access to it."));
        assertTrue(ModelPicker.isModelError("HTTP 400: The model `x` has been decommissioned"));
        assertFalse(ModelPicker.isModelError("HTTP 401: Invalid API Key"));
        assertFalse(ModelPicker.isModelError("HTTP 429: Rate limit reached"));
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

/**
 * The AI services Conuse can talk to. The user always types the model name; the base URL is
 * filled in for every named provider (only Custom asks for one). Claude and Gemini use their own
 * APIs; every other entry speaks the OpenAI-compatible chat-completions format.
 */
public enum ProviderType {
    CLAUDE("Claude (Anthropic)", "https://api.anthropic.com/v1", "e.g. claude-haiku-5-5"),
    OPENAI("OpenAI / ChatGPT", "https://api.openai.com/v1", "e.g. gpt-4o-mini"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta", "e.g. gemini-2.5-flash"),
    GROK("Grok (xAI)", "https://api.x.ai/v1", "e.g. grok-3-mini"),
    GROQ("Groq", "https://api.groq.com/openai/v1", "e.g. llama-3.3-70b-versatile"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "e.g. meta-llama/llama-3.3-70b-instruct"),
    FREEMODEL("FreeModel", "https://freemodel.in/v1", "e.g. gpt-6-luna"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "e.g. deepseek-chat"),
    MISTRAL("Mistral AI", "https://api.mistral.ai/v1", "e.g. mistral-small-latest"),
    TOGETHER("Together AI", "https://api.together.xyz/v1", "e.g. meta-llama/Llama-3.3-70B-Instruct-Turbo"),
    FIREWORKS("Fireworks AI", "https://api.fireworks.ai/inference/v1", "e.g. accounts/fireworks/models/llama-v3p3-70b-instruct"),
    PERPLEXITY("Perplexity", "https://api.perplexity.ai", "e.g. sonar"),
    CEREBRAS("Cerebras", "https://api.cerebras.ai/v1", "e.g. llama-3.3-70b"),
    SAMBANOVA("SambaNova", "https://api.sambanova.ai/v1", "e.g. Meta-Llama-3.3-70B-Instruct"),
    NVIDIA("NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "e.g. meta/llama-3.3-70b-instruct"),
    HUGGINGFACE("Hugging Face", "https://router.huggingface.co/v1", "e.g. meta-llama/Llama-3.3-70B-Instruct"),
    COHERE("Cohere", "https://api.cohere.ai/compatibility/v1", "e.g. command-a-03-2025"),
    QWEN("Alibaba Qwen (DashScope)", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", "e.g. qwen-plus"),
    MOONSHOT("Moonshot (Kimi)", "https://api.moonshot.ai/v1", "e.g. moonshot-v1-8k"),
    ZAI("Zhipu GLM (Z.ai)", "https://api.z.ai/api/paas/v4", "e.g. glm-4.5-flash"),
    CUSTOM("Custom (any OpenAI-compatible URL)", "", "e.g. llama3.1");

    public final String title;
    public final String defaultBaseUrl;
    public final String modelHint;

    ProviderType(String title, String defaultBaseUrl, String modelHint) {
        this.title = title;
        this.defaultBaseUrl = defaultBaseUrl;
        this.modelHint = modelHint;
    }

    public boolean isOpenAiCompatible() {
        return this != CLAUDE && this != GEMINI;
    }

    public static ProviderType parse(String name) {
        try {
            return valueOf(name);
        } catch (Exception e) {
            return CUSTOM;
        }
    }

    /** The named provider whose URL this is (for keys saved as Custom), or null. */
    public static ProviderType fromBaseUrl(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        if (u.endsWith("/chat/completions")) {
            u = u.substring(0, u.length() - "/chat/completions".length());
        }
        for (ProviderType t : values()) {
            if (t != CUSTOM && !t.defaultBaseUrl.isEmpty() && t.defaultBaseUrl.equalsIgnoreCase(u)) {
                return t;
            }
        }
        return null;
    }
}

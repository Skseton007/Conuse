/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Picks a sensible chat model automatically from the list a provider returns, so the user only
 * chooses the provider and pastes the key. Prefers fast, cheap, chat-capable models and skips
 * speech, embedding, image and moderation models. Pure Java (unit-tested).
 */
public final class ModelPicker {

    /** Parts of model ids that are never chat models. */
    private static final List<String> NOT_CHAT = Arrays.asList(
            "embed", "whisper", "tts", "audio", "speech", "transcrib", "guard", "moderation", "rerank",
            "dall-e", "dalle", "image", "imagen", "realtime", "search", "safety", "orpheus", "playai",
            "computer-use", "veo", "lyria", "aqa", "learnlm", "-live", "native-audio", "babbage", "davinci",
            "ocr", "codestral-embed", "sora", "omni-moderation", "text-embedding");

    /** Per provider: preference groups, best first. A model matches a group if it contains all its parts. */
    private static String[][] preferences(ProviderType type) {
        switch (type) {
            case CLAUDE:
                return new String[][]{{"haiku"}, {"sonnet"}, {"claude"}};
            case OPENAI:
                return new String[][]{{"gpt-4o-mini"}, {"gpt-4.1-mini"}, {"gpt", "mini"}, {"gpt-4o"}, {"gpt"}};
            case GEMINI:
                return new String[][]{{"gemini", "flash"}, {"gemini"}};
            case GROK:
                return new String[][]{{"grok", "mini"}, {"grok", "fast"}, {"grok"}};
            case GROQ:
                return new String[][]{{"llama", "versatile"}, {"llama", "70b"}, {"gpt-oss-120b"}, {"gpt-oss"},
                        {"llama", "instant"}, {"llama"}, {"qwen"}, {"kimi"}, {"gemma"}};
            case OPENROUTER:
                return new String[][]{{"openrouter/auto"}, {"llama-3.3-70b-instruct"}, {"gpt-4o-mini"}, {"llama"}};
            case FREEMODEL:
                return new String[][]{{"gpt-6-luna"}, {"deepseek", "flash"}, {"glm", "flash"}, {"claude", "haiku"},
                        {"gpt"}, {"deepseek"}, {"glm"}, {"claude"}};
            case DEEPSEEK:
                return new String[][]{{"deepseek-chat"}, {"chat"}, {"deepseek"}};
            case MISTRAL:
                return new String[][]{{"mistral-small-latest"}, {"small", "latest"}, {"mistral-medium"}, {"latest"}};
            case PERPLEXITY:
                return new String[][]{{"sonar"}};
            case COHERE:
                return new String[][]{{"command-a"}, {"command-r-plus"}, {"command"}};
            case QWEN:
                return new String[][]{{"qwen-plus"}, {"qwen-turbo"}, {"qwen"}};
            case MOONSHOT:
                return new String[][]{{"kimi", "latest"}, {"kimi"}, {"moonshot-v1-8k"}, {"moonshot"}};
            case ZAI:
                return new String[][]{{"glm", "flash"}, {"glm", "air"}, {"glm"}};
            default:
                return new String[][]{{"llama", "3.3", "70b"}, {"llama", "70b", "instruct"}, {"llama", "instruct"},
                        {"gpt-oss"}, {"qwen", "instruct"}, {"instruct"}, {"chat"}, {"llama"}};
        }
    }

    private ModelPicker() {
    }

    public static boolean isChatModel(String id) {
        String s = id.toLowerCase(Locale.ROOT);
        for (String bad : NOT_CHAT) {
            if (s.contains(bad)) {
                return false;
            }
        }
        return true;
    }

    /** True for ids that are previews/experiments, used only when nothing stable matches. */
    private static boolean isUnstable(String id) {
        String s = id.toLowerCase(Locale.ROOT);
        return s.contains("preview") || s.contains("-exp") || s.contains("experimental") || s.contains("beta");
    }

    /** The best model in the list for this provider, or null if the list has no chat model. */
    public static String pick(ProviderType type, List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        List<String> chat = new ArrayList<>();
        for (String id : ids) {
            if (id != null && !id.trim().isEmpty() && isChatModel(id)) {
                chat.add(id.trim());
            }
        }
        if (chat.isEmpty()) {
            return null;
        }
        for (boolean allowUnstable : new boolean[]{false, true}) {
            for (String[] group : preferences(type)) {
                String best = null;
                for (String id : chat) {
                    if (!allowUnstable && isUnstable(id)) {
                        continue;
                    }
                    if (matches(id, group) && (best == null || newer(id, best))) {
                        best = id;
                    }
                }
                if (best != null) {
                    return best;
                }
            }
        }
        for (String id : chat) {
            if (!isUnstable(id)) {
                return id;
            }
        }
        return chat.get(0);
    }

    /** A built-in model name used when the provider's list cannot be read. */
    public static String fallback(ProviderType type) {
        String hint = type.modelHint;
        return hint.startsWith("e.g. ") ? hint.substring(5) : hint;
    }

    /** Whether an error means the model name is wrong or retired (worth picking another). */
    public static boolean isModelError(String message) {
        if (message == null) {
            return false;
        }
        String m = message.toLowerCase(Locale.ROOT);
        return m.contains("model") && (m.contains("does not exist") || m.contains("not found") || m.contains("decommissioned")
                || m.contains("deprecated") || m.contains("no longer") || m.contains("not supported") || m.contains("invalid model")
                || m.contains("unknown model") || m.contains("not available") || m.contains("do not have access"));
    }

    private static boolean matches(String id, String[] parts) {
        String s = id.toLowerCase(Locale.ROOT);
        for (String p : parts) {
            if (!s.contains(p)) {
                return false;
            }
        }
        return true;
    }

    /** Higher version numbers first; on a tie, shorter (plain alias) ids win. */
    private static boolean newer(String a, String b) {
        int c = compareVersions(a, b);
        if (c != 0) {
            return c > 0;
        }
        return a.length() < b.length();
    }

    static int compareVersions(String a, String b) {
        List<Integer> na = numbers(a);
        List<Integer> nb = numbers(b);
        for (int i = 0; i < Math.min(na.size(), nb.size()); i++) {
            int c = Integer.compare(na.get(i), nb.get(i));
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    private static List<Integer> numbers(String s) {
        List<Integer> out = new ArrayList<>();
        int cur = -1;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                cur = (cur < 0 ? 0 : cur * 10) + (ch - '0');
                if (cur > 99999) {
                    cur = 99999; // dates like 20251001: still comparable, never overflow
                }
            } else if (cur >= 0) {
                out.add(cur);
                cur = -1;
            }
        }
        if (cur >= 0) {
            out.add(cur);
        }
        return out;
    }
}

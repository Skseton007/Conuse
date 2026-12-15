/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Sends one chat request to one key. Uses the platform HttpURLConnection, which on Android is
 * backed by a shared, pooled OkHttp engine: connections are kept alive and reused across calls as
 * long as every response body is read fully and the stream closed (we never call disconnect()).
 * The repo ships no OkHttp library of its own, so nothing new is added.
 *
 * Timeouts are short so a dead or slow key fails fast and the pool moves on at once.
 */
public final class ProviderClient {

    public static final int CONNECT_TIMEOUT_MS = 4000;
    public static final int READ_TIMEOUT_MS = 15000;

    static {
        System.setProperty("http.keepAlive", "true");
        System.setProperty("http.maxConnections", "8");
    }

    public static final class Message {
        public final boolean fromUser;
        public final String text;

        public Message(boolean fromUser, String text) {
            this.fromUser = fromUser;
            this.text = text == null ? "" : text;
        }
    }

    public static final class Request {
        public String system = "";
        public final List<Message> messages = new ArrayList<>();
        /** Room for the answer; "thinking" models also spend tokens on reasoning first. Replies stay short via the prompt. */
        public int maxTokens = 1024;
        public double temperature = 0.4;
        /** Short by default so a slow key fails fast; long only for instruction merging. */
        public int readTimeoutMs = READ_TIMEOUT_MS;
    }

    public static final class Result {
        public String text;
        public long inputTokens;
        public long outputTokens;
        public long latencyMs;
    }

    public static final class ProviderException extends Exception {
        public final AiKey.State state;

        public ProviderException(AiKey.State state, String message) {
            super(message);
            this.state = state;
        }
    }

    private ProviderClient() {
    }

    public static Result complete(AiKey key, String secret, Request req) throws ProviderException {
        if (secret == null || secret.isEmpty()) {
            throw new ProviderException(AiKey.State.INVALID_KEY, "No API key saved for this entry");
        }
        if (key.model == null || key.model.trim().isEmpty()) {
            throw new ProviderException(AiKey.State.ERROR, "No model name set");
        }
        String base = key.effectiveBaseUrl();
        if (base.isEmpty()) {
            throw new ProviderException(AiKey.State.ERROR, "No base URL set");
        }
        long start = System.currentTimeMillis();
        try {
            Result r;
            switch (key.type) {
                case CLAUDE:
                    r = claude(base, key.model.trim(), secret, req);
                    break;
                case GEMINI:
                    r = gemini(base, key.model.trim(), secret, req);
                    break;
                default:
                    r = openAi(key.type, base, key.model.trim(), secret, req);
                    break;
            }
            r.latencyMs = System.currentTimeMillis() - start;
            if (r.text == null || r.text.trim().isEmpty()) {
                throw new ProviderException(AiKey.State.ERROR, "Empty answer from the model");
            }
            r.text = r.text.trim();
            return r;
        } catch (ProviderException e) {
            throw new ProviderException(e.state, KeyVault.scrub(e.getMessage(), secret));
        } catch (SocketTimeoutException e) {
            throw new ProviderException(AiKey.State.ERROR, "Timed out after " + ((System.currentTimeMillis() - start) / 1000) + " s");
        } catch (UnknownHostException e) {
            throw new ProviderException(AiKey.State.ERROR, "Cannot reach the server (no internet or wrong base URL)");
        } catch (IOException e) {
            throw new ProviderException(AiKey.State.ERROR, KeyVault.scrub("Network error: " + e.getMessage(), secret));
        } catch (Exception e) {
            throw new ProviderException(AiKey.State.ERROR, KeyVault.scrub("Unexpected answer: " + e.getMessage(), secret));
        }
    }

    /**
     * Blocking. The model names this key may use, read from the provider's own model list
     * (Claude/OpenAI-compatible: GET /models, Gemini: models that support generateContent).
     */
    public static List<String> listModels(AiKey key, String secret) throws ProviderException {
        if (secret == null || secret.isEmpty()) {
            throw new ProviderException(AiKey.State.INVALID_KEY, "Paste the API key first");
        }
        String base = key.effectiveBaseUrl();
        if (base.isEmpty()) {
            throw new ProviderException(AiKey.State.ERROR, "No base URL set");
        }
        List<String> out = new ArrayList<>();
        try {
            if (key.type == ProviderType.GEMINI) {
                String raw = requestRaw(base + "/models?pageSize=1000", new String[]{"x-goog-api-key", secret}, null, READ_TIMEOUT_MS);
                out.addAll(parseModelList(key.type, raw));
            } else {
                String root = base.endsWith("/chat/completions") ? base.substring(0, base.length() - "/chat/completions".length()) : base;
                String[] headers = key.type == ProviderType.CLAUDE
                        ? new String[]{"x-api-key", secret, "anthropic-version", "2023-06-01"}
                        : new String[]{"Authorization", "Bearer " + secret};
                String url = root + "/models" + (key.type == ProviderType.CLAUDE ? "?limit=1000" : "");
                try {
                    String raw = requestRaw(url, headers, null, READ_TIMEOUT_MS);
                    out.addAll(parseModelList(key.type, raw));
                } catch (ProviderException e) {
                    if (key.type == ProviderType.PERPLEXITY && (e.getMessage().startsWith("HTTP 404") || e.getMessage().startsWith("HTTP 405"))) {
                        java.util.Collections.addAll(out, "sonar", "sonar-pro", "sonar-reasoning", "sonar-reasoning-pro", "sonar-deep-research");
                    } else {
                        throw e;
                    }
                }
            }
        } catch (ProviderException e) {
            throw new ProviderException(e.state, KeyVault.scrub(e.getMessage(), secret));
        } catch (SocketTimeoutException e) {
            throw new ProviderException(AiKey.State.ERROR, "Timed out");
        } catch (UnknownHostException e) {
            throw new ProviderException(AiKey.State.ERROR, "Cannot reach the server (no internet or wrong base URL)");
        } catch (Exception e) {
            throw new ProviderException(AiKey.State.ERROR, KeyVault.scrub("Could not read the model list: " + e.getMessage(), secret));
        }
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        if (out.isEmpty()) {
            throw new ProviderException(AiKey.State.ERROR, "The provider returned no models");
        }
        return out;
    }

    /** Parses a provider's /models response body (supports object.data/models/items and top-level arrays). */
    public static List<String> parseModelList(ProviderType type, String body) throws Exception {
        List<String> out = new ArrayList<>();
        if (body == null) {
            return out;
        }
        String trimmed = body.trim();
        if (trimmed.isEmpty()) {
            return out;
        }
        if (type == ProviderType.GEMINI) {
            JSONObject res = new JSONObject(trimmed);
            JSONArray models = res.optJSONArray("models");
            for (int i = 0; models != null && i < models.length(); i++) {
                JSONObject m = models.getJSONObject(i);
                JSONArray methods = m.optJSONArray("supportedGenerationMethods");
                if (methods != null && methods.toString().contains("generateContent")) {
                    String id = m.optString("name").replaceFirst("^models/", "");
                    if (!id.isEmpty() && !out.contains(id)) {
                        out.add(id);
                    }
                }
            }
            return out;
        }
        JSONArray data;
        if (trimmed.startsWith("[")) {
            data = new JSONArray(trimmed);
        } else {
            JSONObject res = new JSONObject(trimmed);
            data = res.optJSONArray("data");
            if (data == null) {
                data = res.optJSONArray("models");
            }
            if (data == null) {
                data = res.optJSONArray("items");
            }
        }
        for (int i = 0; data != null && i < data.length(); i++) {
            Object item = data.get(i);
            String id;
            if (item instanceof JSONObject) {
                JSONObject obj = (JSONObject) item;
                id = obj.optString("id");
                if (id.isEmpty()) {
                    id = obj.optString("name");
                }
            } else {
                id = String.valueOf(item);
            }
            if (!id.isEmpty() && !out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    // ---- Anthropic Messages API

    private static Result claude(String base, String model, String secret, Request req) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("max_tokens", req.maxTokens);
        body.put("temperature", req.temperature);
        if (!req.system.isEmpty()) {
            body.put("system", req.system);
        }
        body.put("messages", roleMessages(req, "assistant", false));
        String[] headers = {"x-api-key", secret, "anthropic-version", "2023-06-01"};
        JSONObject res = post(base + "/messages", headers, body, req.readTimeoutMs);
        StringBuilder sb = new StringBuilder();
        JSONArray content = res.optJSONArray("content");
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject part = content.getJSONObject(i);
                if ("text".equals(part.optString("type"))) {
                    sb.append(part.optString("text"));
                }
            }
        }
        Result r = new Result();
        r.text = sb.toString();
        JSONObject usage = res.optJSONObject("usage");
        if (usage != null) {
            r.inputTokens = usage.optLong("input_tokens");
            r.outputTokens = usage.optLong("output_tokens");
        }
        return r;
    }

    // ---- OpenAI-compatible chat completions (OpenAI, Grok, OpenRouter, Groq and other custom endpoints)

    private static Result openAi(ProviderType type, String base, String model, String secret, Request req) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        if (type == ProviderType.OPENAI) {
            body.put("max_completion_tokens", req.maxTokens);
        } else {
            body.put("max_tokens", req.maxTokens);
            body.put("temperature", req.temperature);
        }
        if (isReasoningModel(model)) {
            body.put("reasoning_effort", "low"); // keep "thinking" short so the answer comes fast
        }
        body.put("messages", roleMessages(req, "assistant", true));
        // No training / no keeping on the provider side where the API lets us ask for it
        if (type == ProviderType.OPENAI) {
            body.put("store", false);
        } else if (type == ProviderType.OPENROUTER) {
            body.put("provider", new JSONObject().put("data_collection", "deny"));
        }
        String url = base.endsWith("/chat/completions") ? base : base + "/chat/completions";
        String[] headers = type == ProviderType.OPENROUTER
                ? new String[]{"Authorization", "Bearer " + secret, "X-Title", "Conuse"}
                : new String[]{"Authorization", "Bearer " + secret};
        JSONObject res = post(url, headers, body, req.readTimeoutMs);
        Result r = new Result();
        JSONArray choices = res.optJSONArray("choices");
        if (choices != null && choices.length() > 0) {
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            if (msg != null && !msg.isNull("content")) {
                r.text = msg.optString("content");
            }
        }
        if ((r.text == null || r.text.trim().isEmpty()) && choices != null && choices.length() > 0
                && "length".equals(choices.getJSONObject(0).optString("finish_reason"))) {
            throw new ProviderException(AiKey.State.ERROR, "The model ran out of tokens before answering");
        }
        JSONObject usage = res.optJSONObject("usage");
        if (usage != null) {
            r.inputTokens = usage.optLong("prompt_tokens");
            r.outputTokens = usage.optLong("completion_tokens");
        }
        return r;
    }

    // ---- Google Gemini generateContent

    private static Result gemini(String base, String model, String secret, Request req) throws Exception {
        JSONObject body = new JSONObject();
        if (!req.system.isEmpty()) {
            body.put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", req.system))));
        }
        JSONArray contents = new JSONArray();
        for (Message m : req.messages) {
            contents.put(new JSONObject()
                    .put("role", m.fromUser ? "user" : "model")
                    .put("parts", new JSONArray().put(new JSONObject().put("text", m.text))));
        }
        body.put("contents", contents);
        body.put("generationConfig", new JSONObject()
                .put("maxOutputTokens", Math.max(req.maxTokens, 1024))
                .put("temperature", req.temperature));
        String modelPath = model.startsWith("models/") ? model : "models/" + model;
        String url = base + "/" + modelPath.replace(" ", "") + ":generateContent";
        JSONObject res = post(url, new String[]{"x-goog-api-key", secret}, body, req.readTimeoutMs);
        Result r = new Result();
        JSONArray candidates = res.optJSONArray("candidates");
        if (candidates != null && candidates.length() > 0) {
            JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            StringBuilder sb = new StringBuilder();
            if (parts != null) {
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject p = parts.getJSONObject(i);
                    if (!p.optBoolean("thought", false)) {
                        sb.append(p.optString("text"));
                    }
                }
            }
            r.text = sb.toString();
            if (r.text.isEmpty()) {
                String reason = candidates.getJSONObject(0).optString("finishReason");
                if (!reason.isEmpty()) {
                    throw new ProviderException(AiKey.State.ERROR, "Empty answer (finish reason: " + reason + ")");
                }
            }
        }
        JSONObject usage = res.optJSONObject("usageMetadata");
        if (usage != null) {
            r.inputTokens = usage.optLong("promptTokenCount");
            r.outputTokens = usage.optLong("candidatesTokenCount") + usage.optLong("thoughtsTokenCount");
        }
        return r;
    }

    // ---- helpers

    /** Models that reason before answering and accept "reasoning_effort". */
    static boolean isReasoningModel(String model) {
        String m = model.toLowerCase(java.util.Locale.ROOT);
        int slash = m.lastIndexOf('/');
        String name = slash >= 0 ? m.substring(slash + 1) : m;
        return name.startsWith("gpt-oss") || name.startsWith("o1") || name.startsWith("o3") || name.startsWith("o4") || name.startsWith("gpt-5");
    }

    private static JSONArray roleMessages(Request req, String assistantRole, boolean includeSystem) throws Exception {
        JSONArray arr = new JSONArray();
        if (includeSystem && !req.system.isEmpty()) {
            arr.put(new JSONObject().put("role", "system").put("content", req.system));
        }
        for (Message m : req.messages) {
            arr.put(new JSONObject().put("role", m.fromUser ? "user" : assistantRole).put("content", m.text));
        }
        return arr;
    }

    private static JSONObject post(String url, String[] headers, JSONObject body, int readTimeoutMs) throws Exception {
        return new JSONObject(requestRaw(url, headers, body, readTimeoutMs));
    }

    private static String requestRaw(String url, String[] headers, JSONObject body, int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(CONNECT_TIMEOUT_MS);
        c.setReadTimeout(readTimeoutMs);
        c.setUseCaches(false);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Connection", "keep-alive");
        for (int i = 0; i + 1 < headers.length; i += 2) {
            c.setRequestProperty(headers[i], headers[i + 1]);
        }
        if (body == null) {
            c.setRequestMethod("GET");
        } else {
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = c.getOutputStream()) {
                os.write(bytes);
            }
        }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = readFully(is);
        if (code >= 200 && code < 300) {
            return text;
        }
        String message = errorMessage(text);
        AiKey.State state;
        if (code == 401 || code == 403 || message.contains("API key not valid") || message.contains("API_KEY_INVALID")
                || message.toLowerCase().contains("invalid api key") || message.toLowerCase().contains("incorrect api key")) {
            state = AiKey.State.INVALID_KEY;
        } else if (code == 429) {
            state = AiKey.State.RATE_LIMITED;
        } else {
            state = AiKey.State.ERROR;
        }
        throw new ProviderException(state, "HTTP " + code + (message.isEmpty() ? "" : ": " + message));
    }

    private static String errorMessage(String body) {
        if (body == null || body.isEmpty()) {
            return "";
        }
        try {
            JSONObject o = new JSONObject(body);
            Object err = o.opt("error");
            if (err instanceof JSONObject) {
                String m = ((JSONObject) err).optString("message");
                if (!m.isEmpty()) {
                    return clip(m);
                }
            } else if (err instanceof String) {
                return clip((String) err);
            }
            String m = o.optString("message");
            if (!m.isEmpty()) {
                return clip(m);
            }
        } catch (Exception ignore) {
        }
        return clip(body);
    }

    private static String clip(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    private static String readFully(InputStream is) throws IOException {
        if (is == null) {
            return "";
        }
        try (InputStream in = is) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}

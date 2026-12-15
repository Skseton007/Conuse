/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.ai.provider;

import org.json.JSONException;
import org.json.JSONObject;

/** One provider key's settings. The secret itself is only in {@link KeyVault}. */
public final class AiKey {

    public enum State { UNTESTED, WORKING, INVALID_KEY, RATE_LIMITED, ERROR }

    public long id;
    public String label = "";
    public ProviderType type = ProviderType.CUSTOM;
    public String model = "";
    public String baseUrl = "";
    public boolean enabled = true;
    public boolean isDefault;
    /** The model was picked by Conuse (not typed by the user). */
    public boolean autoModel;

    // Last known status (shown on the key; updated by every real call and by Test).
    public State state = State.UNTESTED;
    public String stateText = "";
    public long lastLatencyMs;
    public long stateTime;

    public String effectiveBaseUrl() {
        String base = type == ProviderType.CUSTOM || (baseUrl != null && !baseUrl.trim().isEmpty()) ? baseUrl : type.defaultBaseUrl;
        if (base == null) {
            base = "";
        }
        base = base.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public String displayName() {
        return label == null || label.trim().isEmpty() ? type.title : label;
    }

    JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("label", label);
        o.put("type", type.name());
        o.put("model", model);
        o.put("baseUrl", baseUrl);
        o.put("enabled", enabled);
        o.put("default", isDefault);
        o.put("autoModel", autoModel);
        o.put("state", state.name());
        o.put("stateText", stateText);
        o.put("latency", lastLatencyMs);
        o.put("stateTime", stateTime);
        return o;
    }

    static AiKey fromJson(JSONObject o) {
        AiKey k = new AiKey();
        k.id = o.optLong("id");
        k.label = o.optString("label", "");
        k.type = ProviderType.parse(o.optString("type", "CUSTOM"));
        k.model = o.optString("model", "");
        k.baseUrl = o.optString("baseUrl", "");
        k.enabled = o.optBoolean("enabled", true);
        k.isDefault = o.optBoolean("default", false);
        k.autoModel = o.optBoolean("autoModel", false);
        try {
            k.state = State.valueOf(o.optString("state", "UNTESTED"));
        } catch (Exception e) {
            k.state = State.UNTESTED;
        }
        k.stateText = o.optString("stateText", "");
        k.lastLatencyMs = o.optLong("latency");
        k.stateTime = o.optLong("stateTime");
        return k;
    }

    public AiKey copy() {
        try {
            return fromJson(toJson());
        } catch (JSONException e) {
            return this;
        }
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Counts for the end-of-job report: changed, unchanged, failed, and why. Pure Java. */
public final class JobReport {

    public String title = "";
    public int changed;
    public int unchanged;
    public int failed;
    public boolean stopped;
    public String stopReason;
    public long startedAt;
    public long finishedAt;
    /** reason → count, for failed and unchanged items */
    public final LinkedHashMap<String, Integer> reasons = new LinkedHashMap<>();

    public void ok() {
        changed++;
    }

    public void same(String reason) {
        unchanged++;
        add(reason);
    }

    public void fail(String reason) {
        failed++;
        add(reason);
    }

    public void fail(String reason, int count) {
        failed += count;
        reasons.put(reason, (reasons.containsKey(reason) ? reasons.get(reason) : 0) + count);
    }

    private void add(String reason) {
        if (reason == null) {
            reason = "Unknown";
        }
        reasons.put(reason, (reasons.containsKey(reason) ? reasons.get(reason) : 0) + 1);
    }

    public int total() {
        return changed + unchanged + failed;
    }

    /** Plain text for the report dialog. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Changed: ").append(changed).append('\n');
        sb.append("Unchanged: ").append(unchanged).append('\n');
        sb.append("Failed: ").append(failed);
        if (stopped) {
            sb.append("\n\nStopped: ").append(stopReason == null ? "by you" : stopReason);
        }
        if (!reasons.isEmpty()) {
            sb.append("\n\nWhy:");
            for (Map.Entry<String, Integer> e : reasons.entrySet()) {
                sb.append("\n• ").append(e.getKey()).append(" — ").append(e.getValue());
            }
        }
        return sb.toString();
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("title", title);
            o.put("changed", changed);
            o.put("unchanged", unchanged);
            o.put("failed", failed);
            o.put("stopped", stopped);
            if (stopReason != null) {
                o.put("stopReason", stopReason);
            }
            o.put("startedAt", startedAt);
            o.put("finishedAt", finishedAt);
            JSONObject r = new JSONObject();
            for (Map.Entry<String, Integer> e : reasons.entrySet()) {
                r.put(e.getKey(), e.getValue());
            }
            o.put("reasons", r);
        } catch (JSONException ignore) {
        }
        return o;
    }

    public static JobReport fromJson(JSONObject o) {
        JobReport j = new JobReport();
        if (o == null) {
            return j;
        }
        j.title = o.optString("title", "");
        j.changed = o.optInt("changed");
        j.unchanged = o.optInt("unchanged");
        j.failed = o.optInt("failed");
        j.stopped = o.optBoolean("stopped");
        j.stopReason = o.has("stopReason") ? o.optString("stopReason") : null;
        j.startedAt = o.optLong("startedAt");
        j.finishedAt = o.optLong("finishedAt");
        JSONObject r = o.optJSONObject("reasons");
        if (r != null) {
            Iterator<String> it = r.keys();
            while (it.hasNext()) {
                String k = it.next();
                j.reasons.put(k, r.optInt(k));
            }
        }
        return j;
    }
}

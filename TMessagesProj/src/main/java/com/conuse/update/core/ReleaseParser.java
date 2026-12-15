/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Reads GitHub's "list releases" answer (GET /repos/{owner}/{repo}/releases).
 *
 * Every Conuse release body carries one hidden line that the release routine writes (GitHub does not
 * show HTML comments):
 * <pre>
 * &lt;!-- conuse-meta {"versionCode":74089,"versionName":"1.0.0","rollback":false,"rollbackOf":"",
 *      "sha256":{"Conuse-HighEnd-v1.0.0.apk":"ab12…"}} --&gt;
 * </pre>
 * SHA-256 also comes from GitHub's own asset "digest" ("sha256:…") when present; both must agree.
 * Pure (unit-tested).
 */
public final class ReleaseParser {

    public static final String META_START = "<!-- conuse-meta";
    public static final String META_END = "-->";

    private ReleaseParser() {
    }

    public static List<Release> parseList(String json) throws JSONException {
        JSONArray arr = new JSONArray(json);
        List<Release> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) {
                out.add(parse(o));
            }
        }
        return out;
    }

    public static Release parse(JSONObject o) {
        Release r = new Release();
        r.tag = o.optString("tag_name", "");
        r.title = str(o, "name");
        r.htmlUrl = o.optString("html_url", "");
        r.publishedAt = str(o, "published_at");
        r.draft = o.optBoolean("draft", false);
        r.prerelease = o.optBoolean("prerelease", false);
        String body = str(o, "body");

        JSONObject meta = null;
        int start = body.indexOf(META_START);
        if (start >= 0) {
            int end = body.indexOf(META_END, start);
            if (end > start) {
                String metaJson = body.substring(start + META_START.length(), end).trim();
                try {
                    meta = new JSONObject(metaJson);
                } catch (JSONException ignore) {
                }
                body = (body.substring(0, start) + body.substring(end + META_END.length()));
            }
        }
        r.notes = body.replace("\r\n", "\n").trim();

        JSONObject shaMap = null;
        if (meta != null) {
            r.versionCode = meta.optInt("versionCode", 0);
            r.versionName = meta.optString("versionName", "");
            r.rollback = meta.optBoolean("rollback", false);
            r.rollbackOf = meta.optString("rollbackOf", "");
            shaMap = meta.optJSONObject("sha256");
        }
        if (r.versionName.isEmpty()) {
            r.versionName = r.tag.startsWith("v") || r.tag.startsWith("V") ? r.tag.substring(1) : r.tag;
        }

        JSONArray assets = o.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) {
                    continue;
                }
                Release.Asset asset = new Release.Asset();
                asset.name = a.optString("name", "");
                asset.url = a.optString("browser_download_url", "");
                asset.size = a.optLong("size", 0);
                String digest = str(a, "digest");
                String fromGitHub = digest.toLowerCase(Locale.US).startsWith("sha256:") ? digest.substring(7) : "";
                String fromMeta = shaMap != null ? findIgnoreCase(shaMap, asset.name) : "";
                if (!fromGitHub.isEmpty() && !fromMeta.isEmpty() && !Sha256.same(fromGitHub, fromMeta)) {
                    asset.sha256 = "mismatch"; // never installable: the two checksums disagree
                } else {
                    asset.sha256 = (!fromGitHub.isEmpty() ? fromGitHub : fromMeta).toLowerCase(Locale.US);
                }
                r.assets.add(asset);
            }
        }
        return r;
    }

    private static String str(JSONObject o, String key) {
        return o.isNull(key) ? "" : o.optString(key, "");
    }

    private static String findIgnoreCase(JSONObject map, String name) {
        Iterator<String> keys = map.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (k.equalsIgnoreCase(name)) {
                return map.optString(k, "");
            }
        }
        return "";
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.UrlInput;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Search suggestions while typing (setting "Search suggestions", never in incognito). Uses the chosen
 * engine's own suggestion endpoint where it has a public one, else DuckDuckGo's.
 */
final class SearchSuggestions {

    private SearchSuggestions() {
    }

    private static String endpoint(String q) throws Exception {
        String e = URLEncoder.encode(q, "UTF-8");
        UrlInput.Engine engine = BrowserStore.searchEngine();
        switch (engine) {
            case GOOGLE:
                return "https://suggestqueries.google.com/complete/search?client=firefox&q=" + e;
            case BING:
                return "https://api.bing.com/osjson.aspx?query=" + e;
            case BRAVE:
                return "https://search.brave.com/api/suggest?q=" + e;
            case STARTPAGE:
                return "https://www.startpage.com/osuggestions?q=" + e;
            default:
                return "https://duckduckgo.com/ac/?type=list&q=" + e;
        }
    }

    /** Blocking; call on a background thread. OpenSearch JSON: ["query", ["s1", "s2", ...]]. */
    static List<String> fetch(String q) {
        List<String> out = new ArrayList<>();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(endpoint(q)).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() != 200) {
                return out;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && bos.size() < 256 * 1024) {
                    bos.write(buf, 0, n);
                }
            }
            JSONArray a = new JSONArray(bos.toString("UTF-8"));
            JSONArray list = a.optJSONArray(1);
            if (list != null) {
                for (int i = 0; i < list.length() && out.size() < 6; i++) {
                    String s = list.optString(i);
                    if (!s.isEmpty()) {
                        out.add(s);
                    }
                }
            }
        } catch (Exception ignore) {
        } finally {
            if (c != null) {
                try {
                    c.getInputStream().close();
                } catch (Exception ignore) {
                }
            }
        }
        return out;
    }
}

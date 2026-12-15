/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.downloads;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** One entry of the download manager, saved as JSON. */
public final class DownloadItem {

    public static final int QUEUED = 0, RUNNING = 1, PAUSED = 2, DONE = 3, FAILED = 4;
    public static final String FILE = "file", HLS = "hls", YOUTUBE = "youtube";

    /** One file on disk being filled (a normal download has one; YouTube has picture + sound). */
    public static final class Part {
        public String url = "";
        public long total = -1;
        public String got = "";
        public String validator = "";
        public volatile long received;
        public boolean done;
    }

    public long id;
    public String kind = FILE;
    public String url;
    public String name;
    public String mime = "";
    public String referrer = "";
    public String userAgent = "";
    /** YouTube: which streams ("video:1080:mp4", "audio"). */
    public String choice = "";
    public volatile int state = QUEUED;
    public volatile String error = "";
    public volatile String note = "";
    public long time = System.currentTimeMillis();
    /** content:// (or file://) of the finished download. */
    public String uri = "";
    public long size = -1;
    public final List<Part> parts = new ArrayList<>();

    /** Not saved. */
    public volatile long speed;
    public volatile double fraction = -1;

    public synchronized long received() {
        long sum = 0;
        for (Part p : parts) {
            sum += p.received;
        }
        return sum;
    }

    public synchronized long total() {
        if (parts.isEmpty()) {
            return size;
        }
        long sum = 0;
        for (Part p : parts) {
            if (p.total < 0) {
                return -1;
            }
            sum += p.total;
        }
        return sum;
    }

    synchronized JSONObject json() throws JSONException {
        JSONArray a = new JSONArray();
        for (Part p : parts) {
            a.put(new JSONObject().put("u", p.url).put("t", p.total).put("g", p.got)
                    .put("v", p.validator).put("r", p.received).put("d", p.done));
        }
        return new JSONObject().put("id", id).put("kind", kind).put("url", url).put("name", name).put("mime", mime)
                .put("ref", referrer).put("ua", userAgent).put("choice", choice).put("state", state).put("error", error)
                .put("time", time).put("uri", uri).put("size", size).put("parts", a);
    }

    static DownloadItem of(JSONObject o) throws JSONException {
        DownloadItem d = new DownloadItem();
        d.id = o.getLong("id");
        d.kind = o.getString("kind");
        d.url = o.getString("url");
        d.name = o.getString("name");
        d.mime = o.optString("mime");
        d.referrer = o.optString("ref");
        d.userAgent = o.optString("ua");
        d.choice = o.optString("choice");
        d.state = o.getInt("state");
        d.error = o.optString("error");
        d.time = o.optLong("time");
        d.uri = o.optString("uri");
        d.size = o.optLong("size", -1);
        JSONArray a = o.optJSONArray("parts");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject j = a.getJSONObject(i);
            Part p = new Part();
            p.url = j.optString("u");
            p.total = j.optLong("t", -1);
            p.got = j.optString("g");
            p.validator = j.optString("v");
            p.received = j.optLong("r");
            p.done = j.optBoolean("d");
            d.parts.add(p);
        }
        // the app was closed while it ran
        if (d.state == RUNNING || d.state == QUEUED) {
            d.state = PAUSED;
        }
        return d;
    }
}

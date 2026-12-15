package com.conuse.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.conuse.update.core.NotesText;
import com.conuse.update.core.Release;
import com.conuse.update.core.ReleaseParser;
import com.conuse.update.core.Sha256;
import com.conuse.update.core.UpdatePlan;
import com.conuse.update.core.Variant;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class UpdateCoreTest {

    private static final String SHA_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String SHA_B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    private static JSONObject release(String tag, int code, boolean rollback, boolean prerelease, boolean draft, String extraBody) throws Exception {
        String name = tag.substring(1);
        JSONObject meta = new JSONObject().put("versionCode", code).put("versionName", name).put("rollback", rollback)
                .put("rollbackOf", rollback ? "1.0.0" : "")
                .put("sha256", new JSONObject().put("Conuse-HighEnd-" + tag + ".apk", SHA_A));
        JSONObject o = new JSONObject();
        o.put("tag_name", tag).put("name", "Conuse " + tag).put("draft", draft).put("prerelease", prerelease)
                .put("html_url", "https://github.com/x/y/releases/tag/" + tag).put("published_at", "2026-12-15T10:00:00Z")
                .put("body", "## What's New\n- **Faster** downloads\n" + NotesText.END_MARKER + "\n| APK | phone |\n"
                        + ReleaseParser.META_START + " " + meta + " " + ReleaseParser.META_END + "\n" + extraBody);
        JSONArray assets = new JSONArray();
        for (String v : new String[]{"LowEnd", "HighEnd", "Universal"}) {
            assets.put(new JSONObject().put("name", "Conuse-" + v + "-" + tag + ".apk")
                    .put("browser_download_url", "https://example.invalid/" + v + ".apk").put("size", 1000));
        }
        o.put("assets", assets);
        return o;
    }

    @Test
    public void parsesMetaAssetsAndHidesTheMetaLine() throws Exception {
        List<Release> list = ReleaseParser.parseList(new JSONArray().put(release("v1.0.1", 74099, false, false, false, "")).toString());
        Release r = list.get(0);
        assertEquals(74099, r.versionCode);
        assertEquals("1.0.1", r.versionName);
        assertFalse(r.notes.contains("conuse-meta"));
        assertEquals(3, r.assets.size());
        assertEquals(SHA_A, r.apk(Variant.HIGH_END).sha256);
        assertEquals("", r.apk(Variant.LOW_END).sha256); // no checksum = not installable
        assertTrue(r.isStable());
    }

    @Test
    public void gitHubDigestIsUsedAndMustAgreeWithMeta() throws Exception {
        JSONObject o = release("v1.0.1", 74099, false, false, false, "");
        o.getJSONArray("assets").getJSONObject(0).put("digest", "sha256:" + SHA_B); // LowEnd: only GitHub's digest
        o.getJSONArray("assets").getJSONObject(1).put("digest", "sha256:" + SHA_B); // HighEnd: disagrees with meta
        Release r = ReleaseParser.parse(o);
        assertEquals(SHA_B, r.apk(Variant.LOW_END).sha256);
        assertFalse(Sha256.valid(r.apk(Variant.HIGH_END).sha256));
    }

    @Test
    public void releaseWithoutMetaIsIgnored() throws Exception {
        JSONObject o = new JSONObject().put("tag_name", "v9.9.9").put("body", "hello").put("assets", new JSONArray());
        Release r = ReleaseParser.parse(o);
        assertEquals(0, r.versionCode);
        assertFalse(r.isStable());
        assertNull(UpdatePlan.of(java.util.Collections.singletonList(r), 74089, 0).latest);
    }

    @Test
    public void planPicksNewestStableAndOffersRollbackSeparately() throws Exception {
        JSONArray arr = new JSONArray()
                .put(release("v1.0.3", 74119, true, false, false, ""))   // rollback release (code of 1.0.0)
                .put(release("v1.0.2", 74109, false, false, false, ""))
                .put(release("v1.0.4", 74129, false, true, false, ""))   // pre-release: never offered
                .put(release("v1.0.5", 74139, false, false, true, ""))   // draft: never offered
                .put(release("v1.0.1", 74099, false, false, false, ""))
                .put(release("v1.0.0", 74089, false, false, false, ""));
        List<Release> list = ReleaseParser.parseList(arr.toString());

        UpdatePlan p = UpdatePlan.of(list, 74099, 0);
        assertEquals(74109, p.latest.versionCode);
        assertTrue(p.available);
        assertTrue(p.badge);
        assertNotNull(p.rollback);
        assertEquals(74119, p.rollback.versionCode);
        assertEquals(2, p.previous.size());
        assertEquals(74099, p.previous.get(0).versionCode);

        UpdatePlan dismissed = UpdatePlan.of(list, 74099, 74109);
        assertTrue(dismissed.available);
        assertFalse(dismissed.badge);

        UpdatePlan onRollback = UpdatePlan.of(list, 74119, 0);
        assertFalse(onRollback.available); // newest stable (74109) is older than the rollback build
        assertNull(onRollback.rollback);

        UpdatePlan newest = UpdatePlan.of(list, 74109, 0);
        assertFalse(newest.available);
        assertFalse(newest.badge);
    }

    @Test
    public void variantChoiceFollowsCpuAndRam() {
        long gb = 1024L * 1024 * 1024;
        String[] arm64Only = {"arm64-v8a"};
        String[] arm64And32 = {"arm64-v8a", "armeabi-v7a", "armeabi"};
        String[] arm32 = {"armeabi-v7a", "armeabi"};
        String[] x86 = {"x86_64", "x86"};
        assertEquals(Variant.HIGH_END, Variant.choose(arm64Only, 8 * gb));
        assertEquals(Variant.HIGH_END, Variant.choose(arm64Only, 2 * gb)); // cannot run 32-bit
        assertEquals(Variant.HIGH_END, Variant.choose(arm64And32, 6 * gb));
        assertEquals(Variant.LOW_END, Variant.choose(arm64And32, 3 * gb));
        assertEquals(Variant.HIGH_END, Variant.choose(arm64And32, (long) (3.7 * gb))); // a "4 GB" phone
        assertEquals(Variant.LOW_END, Variant.choose(arm32, 2 * gb));
        assertEquals(Variant.UNIVERSAL, Variant.choose(x86, 4 * gb));
        assertFalse(Variant.LOW_END.canRun(arm64Only));
        assertTrue(Variant.UNIVERSAL.canRun(arm64Only));
        assertTrue(Variant.HIGH_END.matches("Conuse-HighEnd-v1.0.0.apk"));
        assertFalse(Variant.HIGH_END.matches("Conuse-HighEnd-v1.0.0.apk.sha256"));
        assertFalse(Variant.LOW_END.matches("Conuse-HighEnd-v1.0.0.apk"));
    }

    @Test
    public void sha256OfFile() throws Exception {
        File f = File.createTempFile("conuse", ".bin");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write("abc".getBytes(StandardCharsets.US_ASCII));
        }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.ofFile(f));
        assertTrue(Sha256.same("BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD", Sha256.ofFile(f)));
        assertFalse(Sha256.same("", ""));
        f.delete();
    }

    @Test
    public void notesForTheAppStopAtTheMarkerAndLosemarkdown() {
        String md = "## What's New\n- **Faster** downloads\n- See [GitHub](https://github.com)\n" + NotesText.END_MARKER + "\n| a | b |";
        String part = NotesText.inAppPart(md);
        assertFalse(part.contains("| a |"));
        assertEquals("What's New\n• Faster downloads\n• See GitHub", NotesText.plain(part));
    }
}

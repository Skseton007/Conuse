/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.conuse.browser.core.FilterEngine;
import com.conuse.browser.core.UrlInput;
import com.conuse.browser.core.YouTubeScripts;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class BrowserCoreTest {

    private static final UrlInput.Engine DDG = UrlInput.Engine.DUCKDUCKGO;

    @Test
    public void addressOrSearch() {
        assertEquals("https://example.com", UrlInput.resolve("example.com", DDG));
        assertEquals("https://m.youtube.com/watch?v=1", UrlInput.resolve("m.youtube.com/watch?v=1", DDG));
        assertEquals("http://localhost:8080", UrlInput.resolve("localhost:8080", DDG));
        assertEquals("http://10.0.0.1/admin", UrlInput.resolve("10.0.0.1/admin", DDG));
        assertEquals("https://x.org/a b", UrlInput.resolve("https://x.org/a b", DDG));
        assertEquals("https://duckduckgo.com/?q=how+to+cook+rice", UrlInput.resolve("how to cook rice", DDG));
        assertEquals("https://duckduckgo.com/?q=hello", UrlInput.resolve("hello", DDG));
        assertEquals("https://www.google.com/search?q=1.5+kg", UrlInput.resolve("1.5 kg", UrlInput.Engine.GOOGLE));
        assertEquals("https://duckduckgo.com/?q=v1.2", UrlInput.resolve("v1.2", DDG));
        assertEquals("about:blank", UrlInput.resolve("  ", DDG));
        assertEquals(UrlInput.Engine.DUCKDUCKGO, UrlInput.Engine.parse("nope"));
    }

    @Test
    public void hosts() {
        assertEquals("m.youtube.com", UrlInput.host("https://m.youtube.com/watch?v=1"));
        assertEquals("a.b.c", UrlInput.host("http://user@A.B.C:80/x"));
        assertEquals("", UrlInput.host("not a url"));
        assertTrue(UrlInput.isYouTube("m.youtube.com"));
        assertTrue(UrlInput.isYouTube("youtube.com"));
        assertTrue(UrlInput.isYouTube("youtu.be"));
        assertFalse(UrlInput.isYouTube("notyoutube.com"));
    }

    private static FilterEngine engine(String... rules) {
        FilterEngine f = new FilterEngine();
        f.addList(String.join("\n", rules));
        return f;
    }

    @Test
    public void domainRules() {
        FilterEngine f = engine("! comment", "[Adblock Plus 2.0]", "||doubleclick.net^", "||ads.example.com^");
        String page = "https://news.site.com/article";
        assertTrue(f.shouldBlock("https://doubleclick.net/x.js", page));
        assertTrue(f.shouldBlock("https://stats.g.doubleclick.net/collect?v=1", page));
        assertFalse(f.shouldBlock("https://notdoubleclick.net/x.js", page));
        assertTrue(f.shouldBlock("https://ads.example.com/banner.png", page));
        assertFalse(f.shouldBlock("https://example.com/banner.png", page));
        assertFalse(f.shouldBlock("data:image/png;base64,xx", page));
    }

    @Test
    public void patternRulesAndAnchors() {
        FilterEngine f = engine("/banner/ads/*", "||cdn.site.com/track^", "|https://evil.", ".gif?ad=", "swf|");
        String page = "https://blog.org/";
        assertTrue(f.shouldBlock("https://img.org/banner/ads/1.png", page));
        assertTrue(f.shouldBlock("https://cdn.site.com/track?id=3", page));
        assertFalse(f.shouldBlock("https://cdn.site.com/tracker.js", page));
        assertTrue(f.shouldBlock("https://evil.example/x", page));
        assertFalse(f.shouldBlock("https://notevil.example/x", page));
        assertTrue(f.shouldBlock("https://x.com/p.gif?ad=1", page));
        assertTrue(f.shouldBlock("https://x.com/movie.swf", page));
        assertFalse(f.shouldBlock("https://x.com/movie.swf?x", page));
    }

    @Test
    public void exceptionsAndOptions() {
        FilterEngine f = engine("||tracker.com^", "@@||tracker.com/allowed^", "||widgets.net^$third-party",
                "||adhost.com^$domain=news.com|~sports.news.com", "@@||trusted.org^$document", "||pop.com^$popup");
        assertTrue(f.shouldBlock("https://tracker.com/t.js", "https://a.com/"));
        assertFalse(f.shouldBlock("https://tracker.com/allowed/t.js", "https://a.com/"));
        assertTrue(f.shouldBlock("https://widgets.net/w.js", "https://a.com/"));
        assertFalse(f.shouldBlock("https://widgets.net/w.js", "https://www.widgets.net/"));
        assertTrue(f.shouldBlock("https://adhost.com/a.js", "https://news.com/"));
        assertFalse(f.shouldBlock("https://adhost.com/a.js", "https://sports.news.com/"));
        assertFalse(f.shouldBlock("https://adhost.com/a.js", "https://other.com/"));
        assertTrue(f.isPageAllowed("https://www.trusted.org/page"));
        assertFalse(f.shouldBlock("https://tracker.com/t.js", "https://trusted.org/"));
        assertFalse(f.shouldBlock("https://pop.com/x", "https://a.com/"));
    }

    @Test
    public void elementHiding() {
        FilterEngine f = engine("##.ad-banner", "example.com##.sidebar-ad", "##div:has-text(Sponsored)", "#@#.ad-banner",
                "##.promo", "example.com#?#.x:-abp-has(.y)", "@@||clean.com^$elemhide");
        String css = f.cssFor("https://www.example.com/");
        assertTrue(css.contains(".sidebar-ad"));
        assertTrue(css.contains(".promo"));
        assertFalse(css.contains(".ad-banner"));
        assertFalse(css.contains("has-text"));
        assertFalse(f.cssFor("https://other.com/").contains(".sidebar-ad"));
        assertEquals("", f.cssFor("https://clean.com/"));
    }

    @Test
    public void ruleCounts() {
        FilterEngine f = engine("||a.com^", "||b.com^", "/ads/*", "##.x", "a.com##.y");
        assertEquals(3, f.networkRuleCount());
        assertEquals(2, f.cosmeticRuleCount());
    }

    @Test
    public void youTubeScriptHasOnlyChosenParts() {
        List<YouTubeScripts.Feature> on = new ArrayList<>(Arrays.asList(YouTubeScripts.Feature.COMMENTS, YouTubeScripts.Feature.SHORTS));
        String css = YouTubeScripts.css(on);
        assertTrue(css.contains("ytm-comment-section-renderer"));
        assertTrue(css.contains("ytm-reel-shelf-renderer"));
        assertFalse(css.contains("ytp-endscreen-content"));
        String js = YouTubeScripts.script(on);
        assertTrue(js.contains("MutationObserver"));
        assertTrue(js.contains("yt-navigate-finish"));
        assertTrue(js.contains("/watch?v="));
        assertFalse(YouTubeScripts.script(Arrays.asList(YouTubeScripts.Feature.COMMENTS)).contains("location.replace"));
    }

    @Test
    public void adsOnlyWithTheBlockAdsSwitch() {
        List<YouTubeScripts.Feature> noAds = new ArrayList<>(Arrays.asList(YouTubeScripts.Feature.values()));
        noAds.remove(YouTubeScripts.Feature.BLOCK_ADS);
        String js = YouTubeScripts.script(noAds).toLowerCase();
        for (String bad : new String[]{"ad-showing", "ytp-ad", "adplacement", "ad-slot-renderer", "skip"}) {
            assertFalse(bad, js.contains(bad));
        }
        String withAds = YouTubeScripts.css(Arrays.asList(YouTubeScripts.Feature.BLOCK_ADS));
        assertTrue(withAds.contains("ad-slot-renderer"));
        assertTrue(withAds.contains(".ytp-ad-module"));
    }

    @Test
    public void adScriptStripsAdSlotsAndNeverDownloadsOrPlaysInBackground() {
        String js = YouTubeScripts.adScript();
        assertTrue(js.contains("adPlacements"));
        assertTrue(js.contains("playerAds"));
        assertTrue(js.contains("JSON.parse"));
        assertTrue(js.contains("ytInitialPlayerResponse"));
        assertTrue(js.contains(".ad-showing"));
        assertTrue(js.contains("__conuseYtAds"));
        String lower = js.toLowerCase();
        for (String bad : new String[]{"visibilitychange", "download", "playbackrate", "blob:"}) {
            assertFalse(bad, lower.contains(bad));
        }
    }

    @Test
    public void jsStringIsSafe() {
        String js = YouTubeScripts.styleScript("id", "a'b\\c</style>\n");
        assertFalse(js.contains("</style>"));
        assertTrue(js.contains("a\\'b\\\\c"));
    }

    @Test
    public void urlEdgeCasesAndCosmeticExclusions() {
        assertEquals("evil.com", UrlInput.host("https://user:pass@evil.com:8443/path"));
        assertEquals("", UrlInput.host("data:text/html,https://evil.com/x"));
        assertEquals("https://example.com#sec", UrlInput.resolve("example.com#sec", DDG));
        assertEquals("https://localhost.evil.com", UrlInput.resolve("localhost.evil.com", DDG));

        FilterEngine f = engine(
                "##.ad-banner",
                "example.com#@#.ad-banner",
                "example.com,~sub.example.com##.promo",
                "||ads.com/track^$replace=/a/b/",
                "||userhost.com/ad^",
                "a*b*c*d*e*f*g*h*i*j"
        );
        assertFalse(f.cssFor("https://example.com/").contains(".ad-banner"));
        assertTrue(f.cssFor("https://other.com/").contains(".ad-banner"));
        assertTrue(f.cssFor("https://example.com/").contains(".promo"));
        assertFalse(f.cssFor("https://sub.example.com/").contains(".promo"));
        assertFalse(f.shouldBlock("https://ads.com/track?x=1", "https://example.com/"));
        assertTrue(f.shouldBlock("https://user:pass@userhost.com/ad?x=1", "https://example.com/"));
        assertTrue(f.shouldBlock("HTTPS://userhost.com/ad", "https://example.com/"));
        assertFalse(f.shouldBlock("https://site.com/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "https://example.com/"));
    }
}

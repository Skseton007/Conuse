/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.ui;

import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.browser.BrowserStore;
import com.conuse.browser.core.YouTubeScripts;
import com.conuse.browser.engine.BrowserEngine;
import com.conuse.browser.engine.gecko.GeckoHost;

import org.mozilla.geckoview.WebExtension;
import org.telegram.messenger.R;

/** YouTube and short videos: what to hide, ad blocking and uBlock Origin's filter lists. */
public class YouTubeActivity extends ScreenActivity {

    @Override
    protected String screenTitle() {
        return "YouTube and short videos";
    }

    @Override
    protected void build() {
        LinearLayout top = section(null);
        row(top, "Open YouTube", null, R.drawable.msg_videocall, () -> BrowserHostActivity.open(this, BrowserStore.YOUTUBE_URL), null);
        LinearLayout ads = section("Ads");
        check(ads, "Skip YouTube ads", "Extra help on top of uBlock Origin: skips an ad that still starts playing",
                BrowserStore.youTubeFeature(YouTubeScripts.Feature.BLOCK_ADS), on -> BrowserStore.setYouTubeFeature(YouTubeScripts.Feature.BLOCK_ADS, on));
        if (BrowserEngine.EngineFactory.usesGecko()) {
            row(ads, "uBlock Origin filter lists", "Updated automatically; open to update now if ads get through", R.drawable.msg_retry, this::openFilterLists, null);
        }
        info(ads, "YouTube changes its ads often. Blocking works most of the time but not always; updating the filter lists usually fixes it.");

        LinearLayout show = section("What YouTube shows");
        showSwitch(show, "Show YouTube recommendations", "Home feed and suggested videos, based on your watch history", YouTubeScripts.Feature.HOME_FEED);
        showSwitch(show, "Show Shorts", "Off: hides Shorts and opens Shorts links as normal videos (also Reels on Instagram and Facebook websites)", YouTubeScripts.Feature.SHORTS);
        showSwitch(show, "Show comments", null, YouTubeScripts.Feature.COMMENTS);
        showSwitch(show, "Show related videos", "Videos next to and under the player", YouTubeScripts.Feature.RELATED);
        info(show, "By default YouTube looks normal, like in any phone browser. Turn a switch off to hide that part.");

        LinearLayout clean = section("Distractions");
        check(clean, "YouTube cleaner", "Hide more parts of YouTube (works like Unhook)", BrowserStore.youTubeEnabled(), on -> {
            BrowserStore.setYouTubeEnabled(on);
            refresh();
        });
        if (BrowserStore.youTubeEnabled()) {
            for (YouTubeScripts.Feature f : YouTubeScripts.Feature.values()) {
                if (!BrowserStore.youTubeOwnSwitch(f)) {
                    check(clean, f.title, null, BrowserStore.youTubeFeature(f), on -> BrowserStore.setYouTubeFeature(f, on));
                }
            }
        }
        info(clean, "Changes apply when you go back to the page; reload it if something is still hidden or shown. Background play is in Browser settings.");
    }

    /** A "Show X" switch: on = shown = hiding feature off. */
    private void showSwitch(LinearLayout parent, String title, String sub, YouTubeScripts.Feature f) {
        check(parent, title, sub, !BrowserStore.youTubeFeature(f), on -> BrowserStore.setYouTubeFeature(f, !on));
    }

    private void openFilterLists() {
        GeckoHost.get().extensions().list().accept(all -> runOnUiThread(() -> {
            if (all != null) {
                for (WebExtension e : all) {
                    if (GeckoHost.UBLOCK_ID.equals(e.id) && e.metaData.optionsPageUrl != null) {
                        BrowserHostActivity.open(this, e.metaData.optionsPageUrl.split("#")[0] + "#3p-filters.html");
                        finish();
                        return;
                    }
                }
            }
            Toast.makeText(this, "uBlock Origin is not installed. Add it in Extensions.", Toast.LENGTH_LONG).show();
        }), err -> {
        });
    }
}

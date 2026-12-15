/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Distraction remover for the YouTube section, written from scratch for Conuse (the idea follows
 * the Unhook extension; no code taken from it). Builds one script that adds a style sheet, keeps it
 * in place with a MutationObserver, and re-checks after YouTube's in-page navigation. With
 * {@link Feature#BLOCK_ADS} (the user's choice, overriding the spec's original rule) it also removes
 * YouTube's ads: {@link #adScript()} strips the ad slots from YouTube's player data before the player
 * reads them and skips any ad that still starts. Never background play or downloads.
 * Pure Java, unit-tested.
 */
public final class YouTubeScripts {

    public enum Feature {
        BLOCK_ADS("Block YouTube ads"),
        HOME_FEED("Hide home feed recommendations"),
        SHORTS("Hide Shorts"),
        COMMENTS("Hide comments"),
        RELATED("Hide related videos next to / under the player"),
        END_SCREEN("Hide end-screen videos and cards"),
        SIDEBAR("Hide the side menu"),
        EXPLORE("Hide Explore, Trending and Subscriptions feed"),
        LIVE_CHAT("Hide live chat"),
        NOTIFICATIONS("Hide the notifications bell"),
        AUTOPLAY_NEXT("Hide \"Up next\" autoplay countdown");

        public final String title;

        Feature(String title) {
            this.title = title;
        }
    }

    private YouTubeScripts() {
    }

    /** CSS for the enabled features. Rules scoped to a page use html[data-conuse-page=…], set by the script. */
    public static String css(List<Feature> on) {
        List<String> rules = new ArrayList<>();
        for (Feature f : on) {
            switch (f) {
                case BLOCK_ADS:
                    rules.add("ad-slot-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-sparkles-text-search-renderer,"
                            + " ytm-companion-ad-renderer, ytm-companion-slot, ytm-promoted-video-renderer, ytm-rich-item-renderer:has(ad-slot-renderer),"
                            + " ytm-item-section-renderer:has(ad-slot-renderer), ytm-statement-banner-renderer, ytm-mealbar-promo-renderer,"
                            + " ytd-ad-slot-renderer, ytd-in-feed-ad-layout-renderer, ytd-banner-promo-renderer, ytd-promoted-sparkles-web-renderer,"
                            + " ytd-rich-item-renderer:has(ytd-ad-slot-renderer), ytd-companion-slot-renderer, ytd-player-legacy-desktop-watch-ads-renderer,"
                            + " #masthead-ad, #player-ads, ytd-engagement-panel-section-list-renderer[target-id=engagement-panel-ads],"
                            + " .ytp-ad-module, .ytp-ad-overlay-container, .ytp-ad-image-overlay, .ytp-ad-text-overlay, .ytp-ad-player-overlay-layout");
                    break;
                case HOME_FEED:
                    rules.add("html[data-conuse-page=home] ytm-rich-grid-renderer, html[data-conuse-page=home] ytm-browse ytm-item-section-renderer,"
                            + " html[data-conuse-page=home] ytd-browse[page-subtype=home] #primary, html[data-conuse-page=home] ytd-rich-grid-renderer,"
                            + " html[data-conuse-page=home] ytm-feed-filter-chip-bar-renderer, html[data-conuse-page=home] ytd-feed-filter-chip-bar-renderer");
                    break;
                case SHORTS:
                    rules.add("ytm-reel-shelf-renderer, ytd-reel-shelf-renderer, ytd-rich-shelf-renderer[is-shorts], ytm-shorts-lockup-view-model,"
                            + " ytm-shorts-lockup-view-model-v2, ytd-reel-item-renderer, ytm-pivot-bar-item-renderer:has(.pivot-shorts),"
                            + " ytd-guide-entry-renderer:has(a[title=Shorts]), ytd-mini-guide-entry-renderer[aria-label=Shorts],"
                            + " a[href^=\"/shorts\"], ytm-rich-section-renderer:has(ytm-shorts-lockup-view-model), grid-shelf-view-model:has(ytm-shorts-lockup-view-model)");
                    break;
                case COMMENTS:
                    rules.add("ytd-comments#comments, #comments, ytm-comments-entry-point-header-renderer, ytm-comment-section-renderer,"
                            + " ytm-engagement-panel-section-list-renderer[panel-target-id*=comment], ytd-engagement-panel-section-list-renderer[target-id*=comment],"
                            + " ytm-slim-video-metadata-section-renderer ytm-comments-entry-point-teaser-renderer");
                    break;
                case RELATED:
                    rules.add("html[data-conuse-page=watch] #related, html[data-conuse-page=watch] ytd-watch-next-secondary-results-renderer,"
                            + " html[data-conuse-page=watch] ytm-item-section-renderer[section-identifier=related-items],"
                            + " html[data-conuse-page=watch] ytm-single-column-watch-next-results-renderer ytm-item-section-renderer:not(:first-child),"
                            + " html[data-conuse-page=watch] ytm-watch-next-secondary-results-renderer");
                    break;
                case END_SCREEN:
                    rules.add(".ytp-endscreen-content, .html5-endscreen, .ytp-ce-element, .ytp-cards-teaser, .ytp-videowall-still,"
                            + " .ytm-autonav-bar, .ytp-suggestion-set, .ytp-pause-overlay");
                    break;
                case SIDEBAR:
                    rules.add("tp-yt-app-drawer#guide, ytd-mini-guide-renderer, #guide-button, ytd-guide-renderer");
                    break;
                case EXPLORE:
                    rules.add("ytd-guide-entry-renderer:has(a[href^=\"/feed/explore\"]), ytd-guide-entry-renderer:has(a[href^=\"/feed/trending\"]),"
                            + " ytm-pivot-bar-item-renderer:has(.pivot-subs), html[data-conuse-page=feed] ytd-browse #primary,"
                            + " html[data-conuse-page=feed] ytm-browse");
                    break;
                case LIVE_CHAT:
                    rules.add("ytd-live-chat-frame, #chat, ytm-live-chat-renderer, ytm-engagement-panel-section-list-renderer[panel-target-id*=live-chat]");
                    break;
                case NOTIFICATIONS:
                    rules.add("ytd-notification-topbar-button-renderer, ytm-notification-topbar-button-renderer");
                    break;
                case AUTOPLAY_NEXT:
                    rules.add(".ytp-autonav-endscreen-countdown-overlay, .ytp-upnext, .ytm-autonav-toggle-button-container");
                    break;
                default:
                    break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String r : rules) {
            sb.append(r).append("{display:none!important}\n");
        }
        return sb.toString();
    }

    /** JS string literal (single quotes) for any text. */
    static String jsString(String s) {
        StringBuilder sb = new StringBuilder("'");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\'':
                    sb.append("\\'");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    break;
                case '<':
                    sb.append("\\x3c");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.append("'").toString();
    }

    /**
     * The page script. Safe to run many times (it checks a marker). Keeps the style element in place,
     * tags the page type on &lt;html&gt;, and (with SHORTS on) opens /shorts/ID as a normal video page.
     */
    public static String script(List<Feature> on) {
        boolean shorts = on.contains(Feature.SHORTS);
        return "(function(){try{"
                + "var css=" + jsString(css(on)) + ";"
                + "var w=window;if(w.__conuseUnhook){w.__conuseUnhook.css=css;w.__conuseUnhook.apply();return;}"
                + "var st={css:css};w.__conuseUnhook=st;"
                + "function page(){var p=location.pathname;"
                + "if(p==='/'||p==='/index'||p==='')return 'home';"
                + "if(p.indexOf('/watch')===0)return 'watch';"
                + "if(p.indexOf('/shorts')===0)return 'shorts';"
                + "if(p.indexOf('/feed/')===0&&p.indexOf('/feed/subscriptions')!==0&&p.indexOf('/feed/library')!==0&&p.indexOf('/feed/history')!==0&&p.indexOf('/feed/you')!==0)return 'feed';"
                + "if(p.indexOf('/results')===0)return 'search';return 'other';}"
                + "st.apply=function(){var d=document.documentElement;if(!d)return;"
                + "var pg=page();if(d.getAttribute('data-conuse-page')!==pg)d.setAttribute('data-conuse-page',pg);"
                + (shorts ? "if(pg==='shorts'){var id=location.pathname.split('/')[2];if(id){location.replace('/watch?v='+id);return;}}" : "")
                + "var s=document.getElementById('conuse-unhook');"
                + "if(!s){s=document.createElement('style');s.id='conuse-unhook';(document.head||d).appendChild(s);}"
                + "if(s.textContent!==st.css)s.textContent=st.css;};"
                + "var t=0;function soon(){if(t)return;t=setTimeout(function(){t=0;st.apply();},120);}"
                + "st.apply();"
                + "new MutationObserver(soon).observe(document,{childList:true,subtree:true});"
                + "['yt-navigate-finish','yt-page-data-updated','state-navigateend','popstate','pageshow'].forEach(function(e){w.addEventListener(e,soon,true);document.addEventListener(e,soon,true);});"
                + "var push=history.pushState;history.pushState=function(){var r=push.apply(this,arguments);soon();return r;};"
                + "var rep=history.replaceState;history.replaceState=function(){var r=rep.apply(this,arguments);soon();return r;};"
                + "}catch(e){}})();";
    }

    /**
     * Runs before YouTube's own scripts (document start). Removes the ad slots (adPlacements,
     * playerAds, adSlots) from every player response YouTube parses — page data, fetch and JSON — so
     * the player has no ads to play, and as a fallback jumps to the end of an ad that still starts
     * and presses "Skip". Safe to run more than once.
     */
    public static String adScript() {
        return "(function(){try{var w=window;if(w.__conuseYtAds)return;w.__conuseYtAds=1;"
                + "var K=['adPlacements','playerAds','adSlots','adBreakHeartbeatParams'];"
                + "function strip(o,d){if(!o||typeof o!=='object'||d>5)return o;"
                + "if(Array.isArray(o)){for(var i=0;i<o.length;i++)strip(o[i],d+1);return o;}"
                + "for(var j=0;j<K.length;j++){if(Object.prototype.hasOwnProperty.call(o,K[j])){try{delete o[K[j]];}catch(e){}}}"
                + "if(o.playerResponse)strip(o.playerResponse,d+1);if(o.response)strip(o.response,d+1);"
                + "if(o.playerConfig)strip(o.playerConfig,d+1);return o;}"
                + "var P=JSON.parse;JSON.parse=function(){var r=P.apply(this,arguments);try{strip(r,0);}catch(e){}return r;};"
                + "if(w.Response&&Response.prototype.json){var RJ=Response.prototype.json;"
                + "Response.prototype.json=function(){return RJ.apply(this,arguments).then(function(r){try{strip(r,0);}catch(e){}return r;});};}"
                + "['ytInitialPlayerResponse','ytInitialData'].forEach(function(n){var v=w[n];if(v)strip(v,0);"
                + "try{Object.defineProperty(w,n,{configurable:true,get:function(){return v;},set:function(x){v=strip(x,0);}});}catch(e){}});"
                + "setInterval(function(){var pl=document.querySelector('.ad-showing,.ad-interrupting');if(!pl)return;"
                + "var vd=pl.querySelector('video');if(vd&&isFinite(vd.duration)&&vd.duration>0&&vd.currentTime<vd.duration-0.3){vd.currentTime=vd.duration;}"
                + "var b=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-skip-button-slot button');"
                + "if(b)b.click();},300);"
                + "}catch(e){}})();";
    }

    /**
     * The fallback half of {@link #adScript()} that works without touching the page's own JavaScript
     * (GeckoView content scripts run isolated): jumps to the end of an ad that still plays and presses Skip.
     */
    public static String adSkipScript() {
        return "(function(){try{if(window.__conuseYtSkip)return;window.__conuseYtSkip=1;"
                + "setInterval(function(){var pl=document.querySelector('.ad-showing,.ad-interrupting');if(!pl)return;"
                + "var vd=pl.querySelector('video');if(vd&&isFinite(vd.duration)&&vd.duration>0&&vd.currentTime<vd.duration-0.3){vd.currentTime=vd.duration;}"
                + "var b=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-skip-button-slot button');"
                + "if(b)b.click();},300);"
                + "}catch(e){}})();";
    }

    /** Ad-blocker CSS injection script for normal pages (same keep-in-place idea). */
    public static String styleScript(String id, String css) {
        return "(function(){try{var css=" + jsString(css) + ";var id=" + jsString(id) + ";"
                + "function a(){var d=document.documentElement;if(!d)return;var s=document.getElementById(id);"
                + "if(!s){s=document.createElement('style');s.id=id;(document.head||d).appendChild(s);}"
                + "if(s.textContent!==css)s.textContent=css;}"
                + "a();if(!window['__'+id]){window['__'+id]=1;var t=0;new MutationObserver(function(){if(t)return;t=setTimeout(function(){t=0;a();},300);})"
                + ".observe(document,{childList:true,subtree:false});document.addEventListener('DOMContentLoaded',a);}"
                + "}catch(e){}})();";
    }
}

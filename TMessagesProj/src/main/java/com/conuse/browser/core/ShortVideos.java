/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.core;

/**
 * "Block short videos" for Instagram and Facebook in the browser (YouTube Shorts are handled by
 * {@link YouTubeScripts}): hides the reel links and tabs and sends a reel page back to the home page.
 * Both sites change their markup often, so only link addresses and labels are relied on.
 */
public final class ShortVideos {

    private ShortVideos() {
    }

    private static boolean isOn(String host, String domain) {
        return host != null && (host.equals(domain) || host.endsWith("." + domain));
    }

    /** Page script for this host, or null when the site has no short-video feed we handle. */
    public static String script(String host) {
        final String css;
        final String path;
        if (isOn(host, "instagram.com")) {
            css = "a[href=\"/reels/\"],a[href^=\"/reel/\"],a[href^=\"/reels/\"]{display:none!important}";
            path = "^/reels?(/|$)";
        } else if (isOn(host, "facebook.com")) {
            css = "a[href*=\"/reel/\"],a[href=\"/reels/\"],[aria-label=\"Reels\"],[aria-label^=\"Reels,\"]{display:none!important}";
            path = "^/reels?(/|$)";
        } else {
            return null;
        }
        return "(function(){try{if(window.__conuseShorts)return;window.__conuseShorts=1;"
                + "var re=new RegExp(" + YouTubeScripts.jsString(path) + ");var css=" + YouTubeScripts.jsString(css) + ";"
                + "function a(){var d=document.documentElement;if(!d)return;"
                + "if(re.test(location.pathname)){location.replace('/');return;}"
                + "var s=document.getElementById('conuse-shorts');"
                + "if(!s){s=document.createElement('style');s.id='conuse-shorts';(document.head||d).appendChild(s);s.textContent=css;}}"
                + "var t=0;function soon(){if(t)return;t=setTimeout(function(){t=0;a();},200);}"
                + "a();new MutationObserver(soon).observe(document,{childList:true,subtree:true});"
                + "window.addEventListener('popstate',soon,true);"
                + "}catch(e){}})();";
    }
}

package com.conuse.browser;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.conuse.browser.core.ShortVideos;

import org.junit.Test;

public class ShortVideosTest {

    @Test
    public void onlyInstagramAndFacebook() {
        assertNotNull(ShortVideos.script("www.instagram.com"));
        assertNotNull(ShortVideos.script("m.facebook.com"));
        assertNotNull(ShortVideos.script("facebook.com"));
        assertNull(ShortVideos.script("notfacebook.com"));
        assertNull(ShortVideos.script("example.com"));
        assertNull(ShortVideos.script(""));
    }
}

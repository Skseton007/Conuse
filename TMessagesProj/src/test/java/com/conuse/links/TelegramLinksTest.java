package com.conuse.links;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TelegramLinksTest {

    @Test
    public void chatLinksOpenInTheApp() {
        for (String url : new String[]{"https://t.me/durov", "http://telegram.me/durov/12", "t.me/+AbCdEf", "https://durov.t.me",
                "https://telegram.dog/joinchat/x", "https://t.me/c/123/4?single"}) {
            assertTrue(url, TelegramLinks.opensInApp(url));
        }
        for (String url : new String[]{"https://t.me", "https://t.me/", "https://t.me/s/durov", "https://t.me/share/url?url=x",
                "https://telegram.org/faq", "https://example.com/t.me/durov", "https://nott.me/durov"}) {
            assertFalse(url, TelegramLinks.opensInApp(url));
        }
    }

    @Test
    public void searchUsesTheNameInsideALink() {
        assertEquals("durov", TelegramLinks.searchText("@durov"));
        assertEquals("durov", TelegramLinks.searchText("https://t.me/durov"));
        assertEquals("durov", TelegramLinks.searchText("durov.t.me"));
        assertEquals("durov", TelegramLinks.searchText("tg://resolve?domain=durov"));
        assertEquals("my channel", TelegramLinks.searchText("my channel"));
        assertEquals("https://t.me/durov/12", TelegramLinks.searchText("https://t.me/durov/12"));
    }
}

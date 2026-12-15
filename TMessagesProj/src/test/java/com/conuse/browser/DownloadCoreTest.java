package com.conuse.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.conuse.browser.core.Chunks;
import com.conuse.browser.core.FileNames;
import com.conuse.browser.core.HlsPlaylist;

import org.junit.Test;

public class DownloadCoreTest {

    @Test
    public void chunksCoverTheFileAndResume() {
        Chunks c = new Chunks(Chunks.SIZE * 2 + 10);
        assertEquals(3, c.got.length);
        assertEquals(10, c.length(2));
        assertFalse(c.complete());
        c.got[0] = Chunks.SIZE;
        c.got[2] = 10;
        Chunks d = new Chunks(Chunks.SIZE * 2 + 10);
        d.restore(c.save());
        assertTrue(d.done(0));
        assertFalse(d.done(1));
        assertEquals(Chunks.SIZE + 10, d.received());
        d.got[1] = Chunks.SIZE;
        assertTrue(d.complete());
        d.restore("1,2"); // wrong shape is ignored
        assertTrue(d.complete());
        assertEquals(12345, Chunks.totalFromContentRange("bytes 0-0/12345"));
        assertEquals(-1, Chunks.totalFromContentRange("bytes 0-0/*"));
    }

    @Test
    public void hlsMasterAndMedia() {
        HlsPlaylist m = HlsPlaylist.parse("https://a.com/v/master.m3u8",
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\n360.m3u8\n");
        assertEquals("https://a.com/v/360.m3u8", m.variants.get(0).url);
        assertEquals(360, m.variants.get(0).height);
        HlsPlaylist s = HlsPlaylist.parse("https://a.com/v/360.m3u8", "#EXTM3U\n#EXTINF:4,\na.ts\n#EXTINF:4,\nb.ts\n#EXT-X-ENDLIST\n");
        assertNull(s.unsupported);
        assertEquals(2, s.segments.size());
        assertNotNull(HlsPlaylist.parse("https://a.com/x", "#EXTM3U\n#EXTINF:4,\na.ts\n").unsupported);
        assertNotNull(HlsPlaylist.parse("https://a.com/x", "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\na.ts\n#EXT-X-ENDLIST").unsupported);
    }

    @Test
    public void fileNames() {
        assertEquals("a b.pdf", FileNames.guess("https://x.com/dl?id=1", "attachment; filename=\"a b.pdf\""));
        assertEquals("ré.txt", FileNames.guess("https://x.com/", "attachment; filename*=UTF-8''r%C3%A9.txt"));
        assertEquals("photo.jpg", FileNames.guess("https://x.com/p/photo.jpg?w=2", null));
        assertEquals("etc passwd", FileNames.clean("../etc/passwd"));
        assertEquals("pdf", FileNames.extension("A.PDF"));
    }
}

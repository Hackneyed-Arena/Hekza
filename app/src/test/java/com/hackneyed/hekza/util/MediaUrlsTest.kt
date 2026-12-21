package com.hackneyed.hekza.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUrlsTest {

    @Test
    fun normalizesMimeTypes() {
        assertEquals("video/mp2t", MediaUrls.normalizeMime("application/octet-stream-ts"))
        assertEquals("video/mp4", MediaUrls.normalizeMime("Video/MP4; codecs=avc1"))
        assertEquals(
            "application/vnd.apple.mpegurl",
            MediaUrls.normalizeMime("application/x-mpegURL"),
        )
        assertNull(MediaUrls.normalizeMime(null))
        assertNull(MediaUrls.normalizeMime("   "))
    }

    @Test
    fun recognisesManifestsFromPrefixes() {
        assertEquals(
            MediaUrls.ManifestKind.HLS,
            MediaUrls.manifestKind("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1"),
        )
        assertEquals(MediaUrls.ManifestKind.HLS, MediaUrls.manifestKind("\uFEFF  #EXTM3U"))
        assertEquals(
            MediaUrls.ManifestKind.DASH,
            MediaUrls.manifestKind("<?xml version=\"1.0\"?>\n<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\">"),
        )
        assertEquals(MediaUrls.ManifestKind.DASH, MediaUrls.manifestKind("<MPD>"))
        assertNull(MediaUrls.manifestKind("<html><body>hello"))
        assertNull(MediaUrls.manifestKind(""))
    }

    @Test
    fun stripsQueryForBaseUrls() {
        assertEquals(
            "https://cdn.example.com/video/master.m3u8",
            MediaUrls.baseUrl("https://cdn.example.com/video/master.m3u8?token=1#x"),
        )
    }

    @Test
    fun detectsSegmentUrls() {
        assertTrue(MediaUrls.isSegmentUrl("https://x/a/seg-1.ts"))
        assertTrue(MediaUrls.isSegmentUrl("https://x/a/file.m4s"))
        assertTrue(MediaUrls.isSegmentUrl("https://x/a/segment12"))
        assertFalse(MediaUrls.isSegmentUrl("https://x/movie.mp4"))
        assertFalse(MediaUrls.isSegmentUrl("https://x/master.m3u8"))
    }
}

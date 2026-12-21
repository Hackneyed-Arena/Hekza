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
        // Subtitle tracks stay separate entries even with a segment-like name.
        assertFalse(MediaUrls.isSegmentUrl("https://x/a/seg1.vtt"))
        assertFalse(MediaUrls.isSegmentUrl("https://x/a/seg1.srt"))
    }

    @Test
    fun recognisesSubtitleBodies() {
        assertEquals("vtt", MediaUrls.subtitleExtension("WEBVTT\n\n00:00.000 --> 00:01.000"))
        assertEquals(
            "srt",
            MediaUrls.subtitleExtension("1\n00:00:01,000 --> 00:00:02,000\nHello"),
        )
        assertEquals(
            "ass",
            MediaUrls.subtitleExtension("[Script Info]\nTitle: x\n[Events]\nDialogue: 0,..."),
        )
        assertNull(MediaUrls.subtitleExtension("#EXTM3U\n#EXTINF:10,\nseg.ts"))
        assertEquals("text/vtt", MediaUrls.subtitleMime("vtt"))
        assertEquals("vtt", MediaUrls.subtitleExtensionForMime("text/vtt; charset=utf-8"))
    }

    @Test
    fun splitsAndMergesUrlIdentity() {
        assertEquals("https://cdn.example.com:8443", MediaUrls.origin("https://cdn.example.com:8443/a/b?x=1"))
        assertEquals(
            "https://cdn.example.com/a/b",
            MediaUrls.normalizedPath("https://cdn.example.com/a/b?token=1#frag"),
        )
        assertEquals(
            mapOf("token" to "old", "id" to "2"),
            MediaUrls.queryParameters("https://cdn.example.com/a/b?token=old&id=2"),
        )
        assertEquals(
            "https://cdn.example.com/a/b?token=new&id=2&expires=9",
            MediaUrls.withQueryDelta(
                "https://cdn.example.com/a/b?token=old&id=2",
                mapOf("token" to "new", "expires" to "9"),
            ),
        )
    }
}

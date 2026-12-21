package com.hackneyed.hekza.downloader.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistParserTest {

    private val masterUrl = "https://cdn.example.com/hls/master.m3u8"

    @Test
    fun parsesMasterVariantsAndResolvesRelativeUrls() {
        val playlist = HlsPlaylistParser.parse(
            masterUrl,
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,NAME="360"
            360/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720,NAME="720"
            https://cdn.example.com/hls/720/index.m3u8
            """.trimIndent(),
        )

        val master = playlist as HlsPlaylist.Master
        assertEquals(2, master.variants.size)
        assertEquals("https://cdn.example.com/hls/360/index.m3u8", master.variants[0].url)
        assertEquals(800_000L, master.variants[0].bandwidth)
        assertEquals("1280x720", master.variants[1].resolution)
        assertEquals(2_400_000L, master.variants[1].bandwidth)
    }

    @Test
    fun parsesMediaPlaylistWithInitKeyAndByteRanges() {
        val playlist = HlsPlaylistParser.parse(
            "https://cdn.example.com/hls/720/index.m3u8",
            """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MEDIA-SEQUENCE:10
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="1200@0"
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:9.0,
            seg0.m4s
            #EXT-X-BYTERANGE:5000@1200
            #EXTINF:9.0,
            seg0.m4s
            #EXTINF:9.0,
            https://other.example.com/seg2.m4s
            #EXT-X-ENDLIST
            """.trimIndent(),
        )

        val media = playlist as HlsPlaylist.Media
        assertEquals(3, media.segments.size)
        assertFalse(media.isLive)
        assertTrue(media.isFmp4)

        val init = media.initSegment!!
        assertEquals("https://cdn.example.com/hls/720/init.mp4", init.url)
        assertEquals(0L, init.rangeStart)
        assertEquals(1200L, init.rangeLength)

        val first = media.segments[0]
        assertEquals("https://cdn.example.com/hls/720/seg0.m4s", first.url)
        assertNull(first.rangeStart)
        assertEquals("https://cdn.example.com/hls/720/key.bin", first.key!!.uri)

        // IV is derived from the media sequence number.
        val iv = first.key!!.iv!!
        assertEquals(16, iv.size)
        assertEquals(10, iv[15].toInt())

        val second = media.segments[1]
        assertEquals(1200L, second.rangeStart)
        assertEquals(5000L, second.rangeLength)

        // Different host, no range.
        assertNull(media.segments[2].rangeStart)
    }

    @Test
    fun parsesExplicitIv() {
        val media = HlsPlaylistParser.parse(
            "https://cdn.example.com/index.m3u8",
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x0102030405060708090a0b0c0d0e0f10
            #EXTINF:4,
            seg.ts
            #EXT-X-ENDLIST
            """.trimIndent(),
        ) as HlsPlaylist.Media

        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16),
            media.segments.single().key!!.iv!!.map { it.toInt() },
        )
    }

    @Test
    fun detectsLivePlaylists() {
        val media = HlsPlaylistParser.parse(
            "https://cdn.example.com/live.m3u8",
            """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXTINF:6,
            seg1.ts
            #EXTINF:6,
            seg2.ts
            """.trimIndent(),
        ) as HlsPlaylist.Media

        assertTrue(media.isLive)
    }

    @Test
    fun rejectsDrmProtectedStreams() {
        val playlist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://key"
            #EXTINF:4,
            seg.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val error = assertThrows(UnsupportedStreamException::class.java) {
            HlsPlaylistParser.parse("https://cdn.example.com/index.m3u8", playlist)
        }
        assertTrue(error.message!!.contains("DRM"))
    }

    @Test
    fun rejectsNonIdentityKeyFormats() {
        val playlist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",KEYFORMAT="com.apple.streamingkeydelivery"
            #EXTINF:4,
            seg.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val error = assertThrows(UnsupportedStreamException::class.java) {
            HlsPlaylistParser.parse("https://cdn.example.com/index.m3u8", playlist)
        }
        assertTrue(error.message!!.contains("KEYFORMAT"))
    }

    @Test
    fun rejectsAesKeyWithoutUri() {
        assertThrows(UnsupportedStreamException::class.java) {
            HlsPlaylistParser.parse(
                "https://cdn.example.com/index.m3u8",
                "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128\n#EXTINF:4,\nseg.ts\n#EXT-X-ENDLIST\n",
            )
        }
    }

    @Test
    fun marksMultiKeyPlaylists() {
        val media = HlsPlaylistParser.parse(
            "https://cdn.example.com/index.m3u8",
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key1.bin"
            #EXTINF:4,
            seg1.ts
            #EXT-X-KEY:METHOD=AES-128,URI="key2.bin"
            #EXTINF:4,
            seg2.ts
            #EXT-X-ENDLIST
            """.trimIndent(),
        ) as HlsPlaylist.Media

        assertTrue(media.isMultiKey)
        assertEquals(
            listOf(
                "https://cdn.example.com/key1.bin",
                "https://cdn.example.com/key2.bin",
            ),
            media.keyUrls,
        )
        assertEquals(
            "https://cdn.example.com/key2.bin",
            media.segments[1].key!!.uri,
        )
    }

    @Test
    fun resolvesProtocolRelativeKeyUri() {
        val media = HlsPlaylistParser.parse(
            "https://cdn.example.com/hls/index.m3u8",
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"//keys.example.com/k.bin\"\n" +
                "#EXTINF:4,\nseg.ts\n#EXT-X-ENDLIST\n",
        ) as HlsPlaylist.Media

        assertEquals("https://keys.example.com/k.bin", media.segments.single().key!!.uri)
    }

    @Test
    fun sequenceNumberAdvancesAcrossDiscardedPreroll() {
        val media = HlsPlaylistParser.parse(
            "https://cdn.example.com/index.m3u8",
            """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:5
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:5,
            ad.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:10,
            seg1.ts
            #EXT-X-ENDLIST
            """.trimIndent(),
        ) as HlsPlaylist.Media

        assertEquals(1, media.segments.size)
        // The discarded pre-roll still consumed sequence number 5.
        assertEquals(6, media.segments.single().key!!.iv!!.last().toInt())
    }

    @Test
    fun rejectsPlaylistsWithoutSegments() {
        assertThrows(UnsupportedStreamException::class.java) {
            HlsPlaylistParser.parse(
                "https://cdn.example.com/index.m3u8",
                "#EXTM3U\n#EXT-X-ENDLIST",
            )
        }
    }

    @Test
    fun rejectsLivePlaylists() {
        assertThrows(UnsupportedStreamException::class.java) {
            HlsPlaylistParser.parse(
                "https://cdn.example.com/index.m3u8",
                "#EXTM3U\n#EXT-X-PLAYLIST-TYPE:LIVE\n#EXTINF:10,\nseg1.ts\n",
            )
        }
    }

    @Test
    fun discardsSingleSegmentPrerollBeforeDiscontinuity() {
        val playlist = HlsPlaylistParser.parse(
            "https://cdn.example.com/index.m3u8",
            "#EXTM3U\n#EXTINF:5,\nad.ts\n#EXT-X-DISCONTINUITY\n" +
                "#EXTINF:10,\nseg1.ts\n#EXTINF:10,\nseg2.ts\n#EXT-X-ENDLIST\n",
        ) as HlsPlaylist.Media

        assertEquals(listOf("seg1.ts", "seg2.ts"), playlist.segments.map { it.url.substringAfterLast('/') })
    }

    @Test
    fun keepsMultiSegmentRunsAcrossDiscontinuity() {
        val playlist = HlsPlaylistParser.parse(
            "https://cdn.example.com/index.m3u8",
            "#EXTM3U\n#EXTINF:10,\nseg1.ts\n#EXTINF:10,\nseg2.ts\n" +
                "#EXT-X-DISCONTINUITY\n#EXTINF:10,\nseg3.ts\n#EXT-X-ENDLIST\n",
        ) as HlsPlaylist.Media

        assertEquals(3, playlist.segments.size)
    }

    @Test
    fun detectsHlsUrls() {
        assertTrue(HlsPlaylistParser.isHls("https://x.dev/a/master.m3u8?token=1"))
        assertTrue(HlsPlaylistParser.isHls("https://x.dev/stream", "application/vnd.apple.mpegurl"))
        assertFalse(HlsPlaylistParser.isHls("https://x.dev/a/file.mp4"))
    }
}

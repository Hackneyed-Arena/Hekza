package com.hackneyed.hekza.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PendingPlaylistsTest {

    private val playlist = "https://cdn.example.com/hls/index.m3u8"
    private val parts = listOf(
        "https://cdn.example.com/hls/seg0.ts?token=old&id=0",
        "https://cdn.example.com/hls/seg1.ts?token=old&id=1",
        "https://other.example.com/seg2.ts?token=old",
    )

    @Test
    fun transplantsRefreshedTokenAcrossSameOrigin() {
        val cache = PendingPlaylists()
        cache.register(playlist, parts)

        val refresh = cache.onResourceLoaded(
            "https://cdn.example.com/hls/seg1.ts?token=new&expires=99&id=1",
        )

        assertNotNull(refresh)
        assertEquals("new", refresh!!.delta["token"])
        assertEquals("99", refresh.delta["expires"])
        // Part-specific parameters survive, the shared token is replaced.
        assertEquals(
            "https://cdn.example.com/hls/seg0.ts?token=new&id=0&expires=99",
            refresh.parts[0],
        )
        assertEquals(
            "https://cdn.example.com/hls/seg1.ts?token=new&id=1&expires=99",
            refresh.parts[1],
        )
        // Another origin is never rewritten.
        assertEquals(parts[2], refresh.parts[2])
    }

    @Test
    fun ignoresRequestsForUnknownPaths() {
        val cache = PendingPlaylists()
        cache.register(playlist, parts)
        assertNull(cache.onResourceLoaded("https://cdn.example.com/hls/other.ts?token=new"))
    }

    @Test
    fun keepsAtMostThirtyTwoPlaylists() {
        val cache = PendingPlaylists()
        repeat(40) { index ->
            cache.register(
                "https://cdn.example.com/hls/$index.m3u8",
                listOf("https://cdn.example.com/hls/$index/seg.ts?t=1"),
            )
        }
        assertEquals(32, cache.size())
        // The oldest entries were evicted.
        assertNull(cache.partsOf("https://cdn.example.com/hls/0.m3u8"))
        assertNotNull(cache.partsOf("https://cdn.example.com/hls/39.m3u8"))
    }

    @Test
    fun keepsAlreadyTransplantedPartsOnReregister() {
        val cache = PendingPlaylists()
        cache.register(playlist, parts)
        cache.onResourceLoaded("https://cdn.example.com/hls/seg1.ts?token=new&id=1")

        cache.register(playlist, parts)

        assertEquals(
            "https://cdn.example.com/hls/seg0.ts?token=new&id=0",
            cache.partsOf(playlist)!![0],
        )
    }
}

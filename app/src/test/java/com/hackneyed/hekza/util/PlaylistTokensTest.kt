package com.hackneyed.hekza.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class PlaylistTokensTest {

    @Before
    fun setUp() = PlaylistTokens.clear()

    @After
    fun tearDown() = PlaylistTokens.clear()

    @Test
    fun replacesStaleQueryForMatchingPath() {
        PlaylistTokens.record(listOf("https://cdn.example.com/hls/seg1.ts?token=new&id=1"))

        assertEquals(
            "https://cdn.example.com/hls/seg1.ts?token=new&id=1",
            PlaylistTokens.apply("https://cdn.example.com/hls/seg1.ts?token=old&id=1"),
        )
    }

    @Test
    fun leavesUnknownPathsAlone() {
        PlaylistTokens.record(listOf("https://cdn.example.com/hls/seg1.ts?token=new"))
        assertEquals(
            "https://cdn.example.com/other/seg2.ts?token=old",
            PlaylistTokens.apply("https://cdn.example.com/other/seg2.ts?token=old"),
        )
    }
}

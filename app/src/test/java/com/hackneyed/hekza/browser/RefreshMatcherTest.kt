package com.hackneyed.hekza.browser

import com.hackneyed.hekza.data.DownloadEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshMatcherTest {

    private fun download(
        url: String,
        name: String = "video.m3u8",
        mime: String = "application/vnd.apple.mpegurl",
    ) = DownloadEntity(id = 1, url = url, fileName = name, mimeType = mime)

    @Test
    fun matchesARefreshedTokenOnTheSamePath() {
        val target = download("https://cdn.example.com/v/master.m3u8?token=old")
        assertTrue(
            RefreshMatcher.matches(
                target,
                SniffedLink(
                    url = "https://cdn.example.com/v/master.m3u8?token=new",
                    fileName = "master.m3u8",
                    mimeType = "application/vnd.apple.mpegurl",
                ),
            ),
        )
    }

    @Test
    fun matchesByIdentityWhenTheHostChanged() {
        val target = download("https://a.example.com/x?t=1")
        assertTrue(
            RefreshMatcher.matches(
                target,
                SniffedLink(
                    url = "https://b.example.com/y?t=2",
                    fileName = "video.m3u8",
                    mimeType = "application/vnd.apple.mpegurl",
                ),
            ),
        )
    }

    @Test
    fun rejectsUnrelatedMedia() {
        val target = download("https://cdn.example.com/v/master.m3u8?token=old")
        assertFalse(
            RefreshMatcher.matches(
                target,
                SniffedLink(
                    url = "https://cdn.example.com/other.mp4",
                    fileName = "other.mp4",
                    mimeType = "video/mp4",
                ),
            ),
        )
    }
}

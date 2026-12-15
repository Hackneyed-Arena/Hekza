package com.hackneyed.hekza.downloader.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DashParserTest {

    private val mpdUrl = "https://cdn.example.com/stream/manifest.mpd"

    @Test
    fun parsesSegmentTemplateAndPicksBestVideo() {
        val result = DashParser.parse(
            mpdUrl,
            """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT30S">
              <BaseURL>video/</BaseURL>
              <Period>
                <AdaptationSet mimeType="video/mp4" contentType="video">
                  <SegmentTemplate timescale="1000" duration="4000" startNumber="1"
                      initialization="${'$'}RepresentationID${'$'}/init.mp4"
                      media="${'$'}RepresentationID${'$'}/seg-${'$'}Number%05d${'$'}.m4s"/>
                  <Representation id="720" bandwidth="2000000" width="1280" height="720"/>
                  <Representation id="360" bandwidth="500000" width="640" height="360"/>
                </AdaptationSet>
                <AdaptationSet mimeType="audio/mp4" contentType="audio">
                  <SegmentTemplate duration="192512" timescale="48000"
                      initialization="${'$'}RepresentationID${'$'}/init.mp4"
                      media="${'$'}RepresentationID${'$'}/${'$'}Number${'$'}.m4a"/>
                  <Representation id="audio" bandwidth="64000"/>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )

        assertEquals("video/mp4", result.mimeType)
        assertEquals("mp4", result.extension)
        assertEquals(2, result.variants.size)
        assertEquals(2_000_000L, result.selected!!.bandwidth)
        assertEquals("1280x720", result.selected!!.resolution)

        assertEquals(
            "https://cdn.example.com/stream/video/720/init.mp4",
            result.initSegment!!.url,
        )
        // 30s at 4s per segment -> 8 segments, zero-padded numbers.
        assertEquals(8, result.segments.size)
        assertEquals(
            "https://cdn.example.com/stream/video/720/seg-00001.m4s",
            result.segments.first().url,
        )
        assertEquals(
            "https://cdn.example.com/stream/video/720/seg-00008.m4s",
            result.segments.last().url,
        )

        // The separate audio adaptation set is picked up for muxing.
        assertEquals("audio/mp4", result.audioMimeType)
        assertEquals(8, result.audioSegments.size)
        assertEquals(
            "https://cdn.example.com/stream/video/audio/init.mp4",
            result.audioInitSegment!!.url,
        )
    }

    @Test
    fun expandsSegmentTimeline() {
        val result = DashParser.parse(
            mpdUrl,
            """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT10S">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <SegmentTemplate timescale="90000" media="chunk-${'$'}Time${'$'}.m4s" initialization="init.mp4">
                    <SegmentTimeline>
                      <S t="0" d="180000" r="2"/>
                      <S d="90000"/>
                    </SegmentTimeline>
                  </SegmentTemplate>
                  <Representation id="v" bandwidth="1000000"/>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )

        assertEquals(4, result.segments.size)
        assertEquals("https://cdn.example.com/stream/chunk-0.m4s", result.segments[0].url)
        assertEquals("https://cdn.example.com/stream/chunk-180000.m4s", result.segments[1].url)
        assertEquals("https://cdn.example.com/stream/chunk-540000.m4s", result.segments[3].url)
    }

    @Test
    fun parsesSegmentList() {
        val result = DashParser.parse(
            mpdUrl,
            """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT8S">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v" bandwidth="1000">
                    <SegmentList>
                      <Initialization sourceURL="init.mp4"/>
                      <SegmentURL media="s1.m4s" mediaRange="100-199"/>
                      <SegmentURL media="s2.m4s"/>
                    </SegmentList>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
            """.trimIndent(),
        )

        assertEquals(2, result.segments.size)
        assertEquals("https://cdn.example.com/stream/s1.m4s", result.segments[0].url)
        assertEquals(100L, result.segments[0].rangeStart)
        assertEquals(100L, result.segments[0].rangeLength)
        assertEquals("https://cdn.example.com/stream/init.mp4", result.initSegment!!.url)
    }

    @Test
    fun rejectsLiveAndDrm() {
        val live = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="dynamic">
              <Period><AdaptationSet><Representation id="v"/></AdaptationSet></Period>
            </MPD>
        """.trimIndent()
        assertThrows(UnsupportedStreamException::class.java) { DashParser.parse(mpdUrl, live) }

        val drm = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT8S">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"/>
                  <Representation id="v" bandwidth="1000">
                    <SegmentList><SegmentURL media="s1.m4s"/></SegmentList>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        assertThrows(UnsupportedStreamException::class.java) { DashParser.parse(mpdUrl, drm) }
    }

    @Test
    fun selectsRequestedQualityVariant() {
        val mpd = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT8S">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <SegmentTemplate duration="4" timescale="1"
                      initialization="${'$'}RepresentationID${'$'}-init.mp4"
                      media="${'$'}RepresentationID${'$'}-${'$'}Number${'$'}.m4s"/>
                  <Representation id="high" bandwidth="900000" width="1920" height="1080"/>
                  <Representation id="low" bandwidth="200000" width="640" height="360"/>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val auto = DashParser.parse(mpdUrl, mpd)
        assertEquals("high", auto.selected!!.name)

        val low = DashParser.parse(mpdUrl, mpd, variantIndex = 1)
        assertEquals("low", low.selected!!.name)
        assertEquals("https://cdn.example.com/stream/low-init.mp4", low.initSegment!!.url)
        assertEquals("https://cdn.example.com/stream/low-1.m4s", low.segments.first().url)
    }

    @Test
    fun detectsDashUrls() {
        assertTrue(DashParser.isDash("https://x.dev/stream/manifest.mpd?token=1"))
        assertTrue(DashParser.isDash("https://x.dev/stream", "application/dash+xml"))
        assertTrue(!DashParser.isDash("https://x.dev/file.mp4"))
    }
}

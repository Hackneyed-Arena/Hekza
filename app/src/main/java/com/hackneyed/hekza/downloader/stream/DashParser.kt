package com.hackneyed.hekza.downloader.stream

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

data class DashResult(
    val variants: List<StreamVariant>,
    val selected: StreamVariant?,
    val segments: List<StreamSegment>,
    val initSegment: StreamSegment?,
    val mimeType: String,
    val extension: String,
)

/**
 * Minimal MPEG-DASH parser for static, single-period, non-DRM manifests.
 * Supports SegmentTemplate (with $Number$/$Time$/SegmentTimeline) and
 * SegmentList; the best video representation is selected.
 */
object DashParser {

    fun isDash(url: String, mimeType: String? = null): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".mpd") || mimeType?.contains("dash+xml", ignoreCase = true) == true
    }

    fun parse(mpdUrl: String, xml: String): DashResult {
        val document = DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        val mpd = document.documentElement

        if (mpd.getAttribute("type").equals("dynamic", ignoreCase = true)) {
            throw UnsupportedStreamException("Live streams are not supported yet")
        }
        if (mpd.getElementsByTagNameNS("*", "ContentProtection").length > 0) {
            throw UnsupportedStreamException("DRM-protected streams are not supported")
        }

        val mpdBase = resolveUrl(mpdUrl, firstChildText(mpd, "BaseURL").orEmpty())
        val period = firstChild(mpd, "Period")
            ?: throw UnsupportedStreamException("Empty DASH manifest")
        val periodBase = resolveUrl(mpdBase, firstChildText(period, "BaseURL").orEmpty())
        val durationSeconds = parseIsoDuration(
            firstChildText(period, "duration") ?: mpd.getAttribute("mediaPresentationDuration"),
        )

        val adaptations = children(period, "AdaptationSet")
        if (adaptations.isEmpty()) throw UnsupportedStreamException("No DASH streams found")

        val videoAdaptations = adaptations.filter {
            it.getAttribute("contentType").equals("video", true) ||
                it.getAttribute("mimeType").startsWith("video", true)
        }
        val adaptation = videoAdaptations.firstOrNull() ?: adaptations.first()
        val adaptationBase = resolveUrl(
            periodBase,
            firstChildText(adaptation, "BaseURL").orEmpty(),
        )

        val representations = children(adaptation, "Representation")
        if (representations.isEmpty()) throw UnsupportedStreamException("No DASH representations found")

        val variants = representations.map { representation ->
            StreamVariant(
                url = resolveUrl(
                    adaptationBase,
                    firstChildText(representation, "BaseURL").orEmpty(),
                ),
                bandwidth = representation.getAttribute("bandwidth").toLongOrNull() ?: 0L,
                resolution = representation.getAttribute("width")
                    .takeIf { it.isNotBlank() }
                    ?.let { width -> "${width}x${representation.getAttribute("height")}" },
                name = representation.getAttribute("id").takeIf { it.isNotBlank() },
            )
        }

        val best = representations.maxByOrNull {
            it.getAttribute("bandwidth").toLongOrNull() ?: 0L
        } ?: representations.first()
        val bestBandwidth = best.getAttribute("bandwidth").toLongOrNull() ?: 0L
        val bestBase = resolveUrl(adaptationBase, firstChildText(best, "BaseURL").orEmpty())
        val bestId = best.getAttribute("id")

        val mimeType = best.getAttribute("mimeType")
            .ifBlank { adaptation.getAttribute("mimeType") }
            .ifBlank { "video/mp4" }

        val template = firstChild(best, "SegmentTemplate")
            ?: firstChild(adaptation, "SegmentTemplate")
            ?: firstChild(period, "SegmentTemplate")

        val segmentList = firstChild(best, "SegmentList")
            ?: firstChild(adaptation, "SegmentList")
            ?: firstChild(period, "SegmentList")

        val initSegment: StreamSegment?
        val segments: List<StreamSegment>

        if (template != null) {
            val timescale = template.getAttribute("timescale").toLongOrNull() ?: 1L
            val startNumber = template.getAttribute("startNumber").toLongOrNull() ?: 1L
            val mediaTemplate = template.getAttribute("media")
                .takeIf { it.isNotBlank() }
                ?: throw UnsupportedStreamException("Unsupported DASH segment template")

            val initTemplate = template.getAttribute("initialization").takeIf { it.isNotBlank() }
            initSegment = initTemplate?.let {
                StreamSegment(
                    url = resolveUrl(
                        bestBase,
                        expandTemplate(it, bestId, bestBandwidth, startNumber, 0L),
                    ),
                )
            }

            val timeline = firstChild(template, "SegmentTimeline")
            segments = if (timeline != null) {
                val times = mutableListOf<Long>()
                var time = 0L
                for (entry in children(timeline, "S")) {
                    entry.getAttribute("t").toLongOrNull()?.let { time = it }
                    val duration = entry.getAttribute("d").toLongOrNull() ?: continue
                    val repeat = entry.getAttribute("r").toIntOrNull()?.coerceIn(0, 10_000) ?: 0
                    repeat(repeat + 1) {
                        times += time
                        time += duration
                    }
                }
                times.mapIndexed { index, segmentTime ->
                    StreamSegment(
                        url = resolveUrl(
                            bestBase,
                            expandTemplate(
                                mediaTemplate,
                                bestId,
                                bestBandwidth,
                                startNumber + index,
                                segmentTime,
                            ),
                        ),
                    )
                }
            } else {
                val segmentDuration = template.getAttribute("duration").toLongOrNull()
                    ?: throw UnsupportedStreamException("Unsupported DASH segment template")
                if (durationSeconds <= 0.0) {
                    throw UnsupportedStreamException("Cannot determine the stream length")
                }
                val count = kotlin.math.ceil(
                    durationSeconds * timescale / segmentDuration.toDouble(),
                ).toLong().coerceAtLeast(1L)
                (0 until count).map { index ->
                    StreamSegment(
                        url = resolveUrl(
                            bestBase,
                            expandTemplate(
                                mediaTemplate,
                                bestId,
                                bestBandwidth,
                                startNumber + index,
                                index * segmentDuration,
                            ),
                        ),
                    )
                }
            }
        } else if (segmentList != null) {
            initSegment = firstChild(segmentList, "Initialization")?.let { init ->
                init.getAttribute("sourceURL").takeIf { it.isNotBlank() }?.let {
                    StreamSegment(url = resolveUrl(bestBase, it))
                }
            }
            segments = children(segmentList, "SegmentURL").mapNotNull { segment ->
                segment.getAttribute("media").takeIf { it.isNotBlank() }?.let { media ->
                    StreamSegment(
                        url = resolveUrl(bestBase, media),
                        rangeStart = segment.getAttribute("mediaRange")
                            .substringBefore('-')
                            .toLongOrNull(),
                        rangeLength = segment.getAttribute("mediaRange")
                            .substringAfter('-', "")
                            .toLongOrNull()
                            ?.let { end ->
                                end - (segment.getAttribute("mediaRange")
                                    .substringBefore('-')
                                    .toLongOrNull() ?: 0L) + 1
                            },
                    )
                }
            }
        } else {
            throw UnsupportedStreamException("Unsupported DASH manifest (no segment list)")
        }

        if (segments.isEmpty()) throw UnsupportedStreamException("No DASH segments found")

        return DashResult(
            variants = variants,
            selected = variants.maxByOrNull { it.bandwidth },
            segments = segments,
            initSegment = initSegment,
            mimeType = mimeType,
            extension = extensionFor(mimeType),
        )
    }

    private fun extensionFor(mimeType: String): String = when {
        mimeType.contains("webm", true) -> "webm"
        mimeType.contains("audio", true) -> "m4a"
        else -> "mp4"
    }

    private fun expandTemplate(
        template: String,
        representationId: String,
        bandwidth: Long,
        number: Long?,
        time: Long?,
    ): String {
        var result = template
            .replace("\$RepresentationID\$", representationId)
            .replace("\$Bandwidth\$", bandwidth.toString())
        if (number != null) {
            result = result.replace("\$Number\$", number.toString())
            result = Regex("\\\$Number%0(\\d+)d\\\$").replace(result) { match ->
                number.toString().padStart(match.groupValues[1].toInt(), '0')
            }
        }
        if (time != null) result = result.replace("\$Time\$", time.toString())
        return result
    }

    private fun parseIsoDuration(value: String?): Double {
        if (value.isNullOrBlank()) return -1.0
        val match = Regex(
            "^P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?)?$",
        ).find(value.trim()) ?: return -1.0
        val days = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val hours = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val minutes = match.groupValues[3].toDoubleOrNull() ?: 0.0
        val seconds = match.groupValues[4].toDoubleOrNull() ?: 0.0
        return days * 86_400 + hours * 3_600 + minutes * 60 + seconds
    }

    private fun children(parent: Element, tag: String): List<Element> {
        val nodes = parent.childNodes
        val result = ArrayList<Element>()
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            if (node is Element && (node.localName ?: node.tagName.substringAfter(':')) == tag) {
                result += node
            }
        }
        return result
    }

    private fun firstChild(parent: Element, tag: String): Element? =
        children(parent, tag).firstOrNull()

    private fun firstChildText(parent: Element, tag: String): String? =
        firstChild(parent, tag)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
}

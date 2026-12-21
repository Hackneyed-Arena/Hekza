package com.hackneyed.hekza.browser

import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.util.MediaUrls

/**
 * Matches a freshly captured candidate to a download whose signed URL expired.
 * The stable part of the URL (scheme, host, path) or the file identity must be
 * the same; only the query token is expected to change.
 */
object RefreshMatcher {

    fun matches(download: DownloadEntity, candidate: SniffedLink): Boolean {
        val target = download.url.substringBefore('#')
        if (MediaUrls.baseUrl(target) == MediaUrls.baseUrl(candidate.url)) return true
        return download.fileName.equals(candidate.fileName, ignoreCase = true) &&
            download.mimeType.equals(candidate.mimeType, ignoreCase = true)
    }
}

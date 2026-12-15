package com.hackneyed.hekza.downloader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.hackneyed.hekza.data.DownloadEntity
import java.io.File

/**
 * Builds a VIEW intent for a finished download. SAF documents are already
 * content URIs; files in app storage are shared through the FileProvider.
 */
object DownloadOpener {

    fun intentFor(context: Context, download: DownloadEntity): Intent? {
        val target = download.targetUri ?: return null
        val uri: Uri = if (target.startsWith("content://")) {
            Uri.parse(target)
        } else {
            val file = File(target)
            if (!file.exists()) return null
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        }

        val mime = download.mimeType.ifBlank { DownloadFiles.guessMimeType(download.fileName) }
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

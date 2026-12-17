package com.hackneyed.hekza.data

import android.graphics.Bitmap

/** Details shown by the built-in file / APK inspector. */
data class FileInspection(
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val folderPath: String,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Long = 0L,
    val permissions: List<String> = emptyList(),
    val signatureSha256: String? = null,
    val preview: Bitmap? = null,
)

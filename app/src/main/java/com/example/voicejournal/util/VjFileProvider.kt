package com.example.voicejournal.util

import android.net.Uri
import androidx.core.content.FileProvider

/**
 * Custom [FileProvider] that reports [ShareExportHelper.VJ_MIME_TYPE] for `.vj` exports
 * instead of falling back to `application/octet-stream` when messengers query
 * [android.content.ContentResolver.getType].
 */
class VjFileProvider : FileProvider() {

    override fun getType(uri: Uri): String? {
        val fallback = super.getType(uri)
        return resolveMimeType(uri.lastPathSegment, fallback)
    }

    companion object {
        internal fun resolveMimeType(lastPathSegment: String?, fallback: String?): String? {
            return if (lastPathSegment?.endsWith(".vj", ignoreCase = true) == true) {
                ShareExportHelper.VJ_MIME_TYPE
            } else {
                fallback
            }
        }
    }
}

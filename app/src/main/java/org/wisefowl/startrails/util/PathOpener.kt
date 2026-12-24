package org.wisefowl.startrails.util

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.TextView
import android.widget.Toast

/**
 * Shared helpers for making media file paths and folder paths clickable across Star Trails.
 */
object PathOpener {

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    fun styleAsLink(tv: TextView, text: String, onClick: () -> Unit) {
        tv.text = text
        tv.paintFlags = tv.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        tv.isClickable = true
        tv.isFocusable = true
        tv.setOnClickListener { onClick() }
    }

    fun openImage(context: Context, uri: Uri) {
        openMedia(context, uri, "image/jpeg", "Photo is no longer available")
    }

    fun openVideo(context: Context, uri: Uri) {
        openMedia(context, uri, "video/mp4", "Video is no longer available")
    }

    private fun openMedia(context: Context, uri: Uri, mimeType: String, errorMsg: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Opens a relative shared-storage folder (e.g. "Pictures/StarTrails/StarTrails_20261213_184324")
     * in Android's Files app using the ExternalStorage DocumentsProvider URI.
     */
    fun openFolder(context: Context, relativePath: String) {
        val clean = relativePath.trim().trim('/')
        if (clean.isEmpty()) return

        val docUri = DocumentsContract.buildDocumentUri(
            EXTERNAL_STORAGE_AUTHORITY,
            "primary:$clean"
        )

        val candidates = listOf(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            Intent(Intent.ACTION_VIEW).apply {
                data = docUri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        )

        for (intent in candidates) {
            try {
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }

        Toast.makeText(context, "Folder: $clean", Toast.LENGTH_LONG).show()
    }
}

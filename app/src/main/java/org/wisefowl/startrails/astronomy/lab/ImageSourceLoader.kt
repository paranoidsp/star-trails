package org.wisefowl.startrails.astronomy.lab

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns

data class SourceImage(
    val uri: Uri,
    val displayName: String
)

data class CaptureFolderSummary(
    val relativePath: String,
    val displayTitle: String,
    val frameCount: Int
)

object ImageSourceLoader {

    private val NUMBER_CHUNK_REGEX = Regex("""(\d+|\D+)""")

    /**
     * Discovers Star Trails intermediate frame folders saved under Pictures/StarTrails/.
     */
    fun discoverCaptureFolders(context: Context): List<CaptureFolderSummary> {
        val counts = linkedMapOf<String, Int>()
        val projection = arrayOf(
            MediaStore.Images.Media.RELATIVE_PATH
        )
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("Pictures/StarTrails/%")

        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val relIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val rel = cursor.getString(relIdx)?.trim('/') ?: continue
                    // Only include subfolders (not top-level Pictures/StarTrails)
                    if (rel.equals("Pictures/StarTrails", ignoreCase = true)) continue
                    counts[rel] = (counts[rel] ?: 0) + 1
                }
            }
        } catch (_: Exception) {
        }

        return counts.entries
            .map { (path, count) ->
                val folderName = path.substringAfterLast('/')
                CaptureFolderSummary(
                    relativePath = path,
                    displayTitle = folderName,
                    frameCount = count
                )
            }
            .sortedByDescending { it.displayTitle }
    }

    /**
     * Loads all images from a MediaStore relative folder (e.g. "Pictures/StarTrails/StarTrails_20261213_184324").
     */
    fun loadFromMediaStoreFolder(context: Context, relativePath: String): List<SourceImage> {
        val clean = relativePath.trim().trim('/')
        val results = mutableListOf<SourceImage>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME
        )
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} = ? OR ${MediaStore.Images.Media.RELATIVE_PATH} = ?"
        val selectionArgs = arrayOf("$clean/", clean)

        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val name = cursor.getString(nameIdx) ?: "image_$id.jpg"
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    results.add(SourceImage(uri = uri, displayName = name))
                }
            }
        } catch (_: Exception) {
        }

        return results.sortedWith(naturalNameComparator)
    }

    /**
     * Loads all image files directly inside a SAF document tree URI.
     */
    fun loadFromDocumentTree(context: Context, treeUri: Uri): List<SourceImage> {
        val results = mutableListOf<SourceImage>()
        val docId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return emptyList()
        }
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val mime = cursor.getString(mimeIdx) ?: continue
                    if (!mime.startsWith("image/")) continue
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: childId
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    results.add(SourceImage(uri = uri, displayName = name))
                }
            }
        } catch (_: Exception) {
        }

        return results.sortedWith(naturalNameComparator)
    }

    /**
     * Wraps user-picked document URIs with resolved display names, sorted naturally.
     */
    fun loadFromUris(context: Context, uris: List<Uri>): List<SourceImage> {
        val results = uris.mapIndexed { idx, uri ->
            val name = queryDisplayName(context, uri) ?: String.format("image_%04d.jpg", idx + 1)
            SourceImage(uri = uri, displayName = name)
        }
        return results.sortedWith(naturalNameComparator)
    }

    /**
     * Extracts a human-readable relative path from a SAF tree URI if it points to primary storage.
     */
    fun extractRelativePathFromTree(treeUri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            if (docId.startsWith("primary:")) {
                docId.removePrefix("primary:").trim('/')
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private val naturalNameComparator = Comparator<SourceImage> { a, b ->
        compareNatural(a.displayName, b.displayName)
    }

    private fun compareNatural(s1: String, s2: String): Int {
        val c1 = NUMBER_CHUNK_REGEX.findAll(s1).map { it.value }.toList()
        val c2 = NUMBER_CHUNK_REGEX.findAll(s2).map { it.value }.toList()
        val len = minOf(c1.size, c2.size)
        for (i in 0 until len) {
            val a = c1[i]
            val b = c2[i]
            val cmp = if (a.first().isDigit() && b.first().isDigit()) {
                val n1 = a.toLongOrNull()
                val n2 = b.toLongOrNull()
                if (n1 != null && n2 != null && n1 != n2) {
                    n1.compareTo(n2)
                } else {
                    a.compareTo(b, ignoreCase = true)
                }
            } else {
                a.compareTo(b, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return c1.size.compareTo(c2.size)
    }
}

package org.wisefowl.startrails.astronomy.startrails

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedOutput(
    val relativePath: String,
    val uri: Uri
)

class StarTrailStacker(private val context: Context) {

    private var width: Int = 0
    private var height: Int = 0
    private var accumulator: IntArray? = null
    private var frameBuffer: IntArray? = null
    private var frameCount: Int = 0
    private var savedRawFrameCount: Int = 0

    private var sessionStamp: String = ""
    private var sessionOutputUri: Uri? = null
    private var sessionOutputName: String = ""

    @Synchronized
    fun resetSession() {
        accumulator = null
        frameBuffer = null
        width = 0
        height = 0
        frameCount = 0
        savedRawFrameCount = 0
        sessionStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        sessionOutputUri = null
        sessionOutputName = "StarTrails_${sessionStamp}.jpg"
    }

    @Synchronized
    fun getSessionId(): String = sessionStamp

    @Synchronized
    fun getFrameCount(): Int = frameCount

    @Synchronized
    fun getSavedRawFrameCount(): Int = savedRawFrameCount

    @Synchronized
    fun getFramesFolderPath(): String? {
        return if (savedRawFrameCount > 0 && sessionStamp.isNotEmpty()) {
            "Pictures/StarTrails/StarTrails_$sessionStamp"
        } else {
            null
        }
    }

    @Synchronized
    fun addFrame(jpegBytes: ByteArray, blendMode: BlendMode, saveIndividualFrame: Boolean): Bitmap? {
        if (saveIndividualFrame) {
            if (saveRawFrame(jpegBytes, frameCount + 1)) {
                savedRawFrameCount++
            }
        }

        val decoded = decodeUprightBitmap(jpegBytes) ?: return null
        val w = decoded.width
        val h = decoded.height
        val total = w * h

        if (accumulator == null || width != w || height != h) {
            width = w
            height = h
            accumulator = IntArray(total)
            frameBuffer = IntArray(total)
            decoded.getPixels(accumulator!!, 0, w, 0, 0, w, h)
            decoded.recycle()
            frameCount = 1
            return buildPreviewBitmap()
        }

        val acc = accumulator!!
        val frame = frameBuffer!!
        decoded.getPixels(frame, 0, w, 0, 0, w, h)
        decoded.recycle()

        if (blendMode == BlendMode.LIGHTEN) {
            for (i in 0 until total) {
                val a = acc[i]
                val f = frame[i]
                val ar = (a ushr 16) and 0xFF
                val ag = (a ushr 8) and 0xFF
                val ab = a and 0xFF
                val fr = (f ushr 16) and 0xFF
                val fg = (f ushr 8) and 0xFF
                val fb = f and 0xFF
                val r = if (fr > ar) fr else ar
                val g = if (fg > ag) fg else ag
                val b = if (fb > ab) fb else ab
                acc[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        } else {
            // Comet mode: softly fade previous trails (~97.6% retention per frame) before Lighten blend
            val decay = 250
            for (i in 0 until total) {
                val a = acc[i]
                val f = frame[i]
                val ar = (((a ushr 16) and 0xFF) * decay) ushr 8
                val ag = (((a ushr 8) and 0xFF) * decay) ushr 8
                val ab = ((a and 0xFF) * decay) ushr 8
                val fr = (f ushr 16) and 0xFF
                val fg = (f ushr 8) and 0xFF
                val fb = f and 0xFF
                val r = if (fr > ar) fr else ar
                val g = if (fg > ag) fg else ag
                val b = if (fb > ab) fb else ab
                acc[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        frameCount++
        return buildPreviewBitmap()
    }

    fun decodePreviewFromJpeg(jpegBytes: ByteArray): Bitmap? {
        val full = decodeUprightBitmap(jpegBytes) ?: return null
        val maxSide = 1280
        val w = full.width
        val h = full.height
        val scale = maxSide.toFloat() / maxOf(w, h).toFloat()
        if (scale >= 1.0f) return full
        val scaled = Bitmap.createScaledBitmap(
            full,
            (w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1),
            true
        )
        full.recycle()
        return scaled
    }

    @Synchronized
    fun saveStackedOutput(): SavedOutput? {
        val acc = accumulator ?: return null
        if (width <= 0 || height <= 0 || frameCount <= 0) return null

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(acc, 0, width, 0, 0, width, height)

        return try {
            val resolver = context.contentResolver
            val uri = sessionOutputUri ?: run {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, sessionOutputName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/StarTrails"
                    )
                }
                resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)?.also {
                    sessionOutputUri = it
                }
            } ?: return null

            val outStream = try {
                resolver.openOutputStream(uri, "wt")
            } catch (_: Exception) {
                resolver.openOutputStream(uri, "w")
            }
            outStream?.use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
            } ?: return null
            SavedOutput(
                relativePath = "Pictures/StarTrails/$sessionOutputName",
                uri = uri
            )
        } catch (_: Exception) {
            null
        } finally {
            bmp.recycle()
        }
    }

    private fun saveRawFrame(jpegBytes: ByteArray, index: Int): Boolean {
        return try {
            val fileName = String.format(Locale.US, "frame_%04d.jpg", index)
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/StarTrails/StarTrails_$sessionStamp"
                )
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                out.write(jpegBytes)
            } ?: return false
            true
        } catch (_: Exception) {
            // Non-fatal: continue stacking even if raw frame save fails
            false
        }
    }

    private fun buildPreviewBitmap(): Bitmap? {
        val acc = accumulator ?: return null
        if (width <= 0 || height <= 0) return null
        val step = maxOf(1, maxOf(width, height) / 1080)
        val pw = (width + step - 1) / step
        val ph = (height + step - 1) / step
        val previewPixels = IntArray(pw * ph)
        var py = 0
        var y = 0
        while (y < height && py < ph) {
            val rowOffset = y * width
            val pRowOffset = py * pw
            var px = 0
            var x = 0
            while (x < width && px < pw) {
                previewPixels[pRowOffset + px] = acc[rowOffset + x]
                x += step
                px++
            }
            y += step
            py++
        }
        val preview = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        preview.setPixels(previewPixels, 0, pw, 0, 0, pw, ph)
        return preview
    }

    private fun decodeUprightBitmap(jpegBytes: ByteArray): Bitmap? {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(jpegBytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = false
        }
        val raw = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts) ?: return null

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return raw

        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, false)
        raw.recycle()
        return rotated
    }
}

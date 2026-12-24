package org.wisefowl.startrails.astronomy.lab

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

enum class LabOutputMode(val label: String) {
    STAR_TRAILS_JPEG("Star Trails (JPG)"),
    TIMELAPSE_MP4("Timelapse (MP4)"),
    GROWING_TRAILS_MP4("Growing Trails (MP4)")
}

enum class StackStyle(val label: String, val decay: Int?) {
    LIGHTEN("Lighten", null),
    COMET_SHORT("Comet Short", 236),
    COMET_MEDIUM("Comet Med", 246),
    COMET_LONG("Comet Long", 251)
}

enum class VideoResolution(val label: String, val maxLongSide: Int, val maxShortSide: Int, val bitrate: Int) {
    HD_1080P("1080p", 1920, 1080, 14_000_000),
    UHD_4K("4K", 3840, 2160, 32_000_000)
}

data class LabJobConfig(
    val outputMode: LabOutputMode = LabOutputMode.STAR_TRAILS_JPEG,
    val stackStyle: StackStyle = StackStyle.LIGHTEN,
    val fps: Int = 24,
    val resolution: VideoResolution = VideoResolution.HD_1080P
)

data class LabProgress(
    val currentFrame: Int,
    val totalFrames: Int,
    val message: String,
    val previewBitmap: Bitmap? = null
)

data class LabOutputResult(
    val uri: Uri,
    val relativePath: String,
    val folderPath: String,
    val isVideo: Boolean,
    val frameCount: Int
)

class MediaLabProcessor(private val context: Context) {

    suspend fun process(
        images: List<SourceImage>,
        config: LabJobConfig,
        onProgress: (LabProgress) -> Unit
    ): LabOutputResult {
        require(images.isNotEmpty()) { "No images selected" }
        return when (config.outputMode) {
            LabOutputMode.STAR_TRAILS_JPEG -> buildStarTrailsJpeg(images, config.stackStyle, onProgress)
            LabOutputMode.TIMELAPSE_MP4 -> buildTimelapseMp4(images, config, growingTrails = false, onProgress)
            LabOutputMode.GROWING_TRAILS_MP4 -> buildTimelapseMp4(images, config, growingTrails = true, onProgress)
        }
    }

    private suspend fun buildStarTrailsJpeg(
        images: List<SourceImage>,
        style: StackStyle,
        onProgress: (LabProgress) -> Unit
    ): LabOutputResult {
        val total = images.size
        var width = 0
        var height = 0
        var accumulator: IntArray? = null
        var frameBuffer: IntArray? = null
        var stackedCount = 0

        images.forEachIndexed { index, source ->
            currentCoroutineContext().ensureActive()
            val bmp = decodeUprightBitmap(source.uri, maxLongSide = 4096)
            if (bmp != null) {
                val aligned = if (width > 0 && height > 0 && (bmp.width != width || bmp.height != height)) {
                    val scaled = Bitmap.createScaledBitmap(bmp, width, height, true)
                    bmp.recycle()
                    scaled
                } else {
                    bmp
                }

                if (accumulator == null) {
                    width = aligned.width
                    height = aligned.height
                    accumulator = IntArray(width * height)
                    frameBuffer = IntArray(width * height)
                    aligned.getPixels(accumulator!!, 0, width, 0, 0, width, height)
                    aligned.recycle()
                    stackedCount = 1
                } else {
                    val acc = accumulator!!
                    val frame = frameBuffer!!
                    aligned.getPixels(frame, 0, width, 0, 0, width, height)
                    aligned.recycle()
                    blendIntoAccumulator(acc, frame, style.decay)
                    stackedCount++
                }

                val shouldPreview = (index == 0 || index == total - 1 || (index + 1) % 3 == 0)
                val preview = if (shouldPreview) buildPreviewBitmap(accumulator!!, width, height) else null
                onProgress(
                    LabProgress(
                        currentFrame = index + 1,
                        totalFrames = total,
                        message = "Stacking ${index + 1} / $total (${source.displayName})...",
                        previewBitmap = preview
                    )
                )
            }
        }

        val acc = accumulator ?: error("Could not decode any images")
        onProgress(LabProgress(total, total, "Saving stacked JPEG..."))

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "Stacked_${stamp}.jpg"
        val folderPath = "Pictures/StarTrails"
        val outBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        outBmp.setPixels(acc, 0, width, 0, 0, width, height)

        val uri = try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/StarTrails")
            }
            val inserted = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create output JPEG")
            resolver.openOutputStream(inserted)?.use { out ->
                outBmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
            } ?: error("Failed to write output JPEG")
            inserted
        } finally {
            outBmp.recycle()
        }

        return LabOutputResult(
            uri = uri,
            relativePath = "$folderPath/$fileName",
            folderPath = folderPath,
            isVideo = false,
            frameCount = stackedCount
        )
    }

    private suspend fun buildTimelapseMp4(
        images: List<SourceImage>,
        config: LabJobConfig,
        growingTrails: Boolean,
        onProgress: (LabProgress) -> Unit
    ): LabOutputResult {
        val total = images.size
        val firstSize = probeUprightDimensions(images.first().uri)
            ?: error("Could not inspect first image")

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val (outW, outH) = chooseEncoderSize(codec, firstSize.first, firstSize.second, config.resolution)

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, config.resolution.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val prefix = if (growingTrails) "StarTrails" else "Timelapse"
        val fileName = "${prefix}_${stamp}.mp4"
        val folderPath = "Movies/StarTrails"

        val resolver = context.contentResolver
        val videoValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/StarTrails")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val videoUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, videoValues)
            ?: run {
                codec.release()
                error("Failed to create output MP4")
            }

        val pfd = resolver.openFileDescriptor(videoUri, "rw")
            ?: run {
                codec.release()
                resolver.delete(videoUri, null, null)
                error("Failed to open MP4 output descriptor")
            }

        var muxer: MediaMuxer? = null
        var inputSurface: android.view.Surface? = null
        var succeeded = false
        var encodedFrames = 0

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()

            muxer = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxState = MuxerState(muxer, config.fps)

            var accumulator: IntArray? = null
            var frameBuffer: IntArray? = null
            var renderBitmap: Bitmap? = null
            val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)
            val destRect = Rect(0, 0, outW, outH)

            images.forEachIndexed { index, source ->
                currentCoroutineContext().ensureActive()
                val decoded = decodeUprightBitmap(source.uri, maxLongSide = max(outW, outH))
                if (decoded != null) {
                    val frameToDraw: Bitmap = if (growingTrails) {
                        val fitted = fitToExactSize(decoded, outW, outH)
                        decoded.recycle()
                        if (accumulator == null) {
                            accumulator = IntArray(outW * outH)
                            frameBuffer = IntArray(outW * outH)
                            renderBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                            fitted.getPixels(accumulator!!, 0, outW, 0, 0, outW, outH)
                        } else {
                            fitted.getPixels(frameBuffer!!, 0, outW, 0, 0, outW, outH)
                            blendIntoAccumulator(accumulator!!, frameBuffer!!, config.stackStyle.decay)
                        }
                        fitted.recycle()
                        renderBitmap!!.setPixels(accumulator!!, 0, outW, 0, 0, outW, outH)
                        renderBitmap!!
                    } else {
                        decoded
                    }

                    val canvas: Canvas = inputSurface.lockCanvas(null)
                    try {
                        canvas.drawColor(Color.BLACK)
                        if (growingTrails) {
                            canvas.drawBitmap(frameToDraw, null, destRect, drawPaint)
                        } else {
                            val drawRect = computeCenterFitRect(frameToDraw.width, frameToDraw.height, outW, outH)
                            canvas.drawBitmap(frameToDraw, null, drawRect, drawPaint)
                        }
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }

                    encodedFrames++
                    drainEncoder(codec, muxState, endOfStream = false)

                    val shouldPreview = (index == 0 || index == total - 1 || (index + 1) % 3 == 0)
                    val preview = if (shouldPreview) {
                        scaleForPreview(frameToDraw)
                    } else {
                        null
                    }
                    if (!growingTrails) {
                        frameToDraw.recycle()
                    }

                    val verb = if (growingTrails) "Rendering trail video" else "Encoding timelapse"
                    onProgress(
                        LabProgress(
                            currentFrame = index + 1,
                            totalFrames = total,
                            message = "$verb ${index + 1} / $total (${outW}×${outH} @ ${config.fps}fps)...",
                            previewBitmap = preview
                        )
                    )
                }
            }

            renderBitmap?.recycle()
            if (encodedFrames == 0) error("No valid frames could be encoded")

            onProgress(LabProgress(total, total, "Finalizing MP4..."))
            codec.signalEndOfInputStream()
            drainEncoder(codec, muxState, endOfStream = true)

            if (muxState.started) {
                muxer.stop()
            }
            succeeded = true
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            try {
                codec.release()
            } catch (_: Exception) {
            }
            try {
                inputSurface?.release()
            } catch (_: Exception) {
            }
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            try {
                pfd.close()
            } catch (_: Exception) {
            }

            if (succeeded) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(videoUri, doneValues, null, null)
            } else {
                resolver.delete(videoUri, null, null)
            }
        }

        return LabOutputResult(
            uri = videoUri,
            relativePath = "$folderPath/$fileName",
            folderPath = folderPath,
            isVideo = true,
            frameCount = encodedFrames
        )
    }

    private class MuxerState(
        val muxer: MediaMuxer,
        val fps: Int
    ) {
        var trackIndex: Int = -1
        var started: Boolean = false
        var muxedFrames: Long = 0L
    }

    private fun drainEncoder(codec: MediaCodec, state: MuxerState, endOfStream: Boolean) {
        val bufferInfo = MediaCodec.BufferInfo()
        val timeoutUs = if (endOfStream) 25_000L else 5_000L
        var emptyLoops = 0

        while (true) {
            val outIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                    emptyLoops++
                    if (emptyLoops > 120) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!state.started) {
                        state.trackIndex = state.muxer.addTrack(codec.outputFormat)
                        state.muxer.start()
                        state.started = true
                    }
                }
                outIndex >= 0 -> {
                    emptyLoops = 0
                    val encodedData = codec.getOutputBuffer(outIndex)
                    if (encodedData != null) {
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && bufferInfo.size > 0 && state.started) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            bufferInfo.presentationTimeUs = state.muxedFrames * (1_000_000L / state.fps)
                            state.muxer.writeSampleData(state.trackIndex, encodedData, bufferInfo)
                            state.muxedFrames++
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun chooseEncoderSize(
        codec: MediaCodec,
        srcW: Int,
        srcH: Int,
        target: VideoResolution
    ): Pair<Int, Int> {
        val isPortrait = srcH > srcW
        val maxW = if (isPortrait) target.maxShortSide else target.maxLongSide
        val maxH = if (isPortrait) target.maxLongSide else target.maxShortSide

        var scale = min(1.0, min(maxW.toDouble() / srcW, maxH.toDouble() / srcH))
        val caps = try {
            codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
        } catch (_: Exception) {
            null
        }

        repeat(8) {
            val w = ((srcW * scale).toInt() / 16 * 16).coerceAtLeast(320)
            val h = ((srcH * scale).toInt() / 16 * 16).coerceAtLeast(320)
            if (caps == null || caps.isSizeSupported(w, h)) {
                return w to h
            }
            scale *= 0.85
        }
        return if (isPortrait) 1088 to 1440 else 1440 to 1088
    }

    private fun blendIntoAccumulator(acc: IntArray, frame: IntArray, decay: Int?) {
        val total = acc.size
        if (decay == null) {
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
    }

    private fun fitToExactSize(src: Bitmap, outW: Int, outH: Int): Bitmap {
        if (src.width == outW && src.height == outH) {
            return src.copy(Bitmap.Config.ARGB_8888, false)
        }
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val dest = computeCenterFitRect(src.width, src.height, outW, outH)
        canvas.drawBitmap(src, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun computeCenterFitRect(srcW: Int, srcH: Int, outW: Int, outH: Int): Rect {
        val scale = min(outW.toFloat() / srcW, outH.toFloat() / srcH)
        val dw = (srcW * scale).toInt().coerceAtLeast(1)
        val dh = (srcH * scale).toInt().coerceAtLeast(1)
        val left = (outW - dw) / 2
        val top = (outH - dh) / 2
        return Rect(left, top, left + dw, top + dh)
    }

    private fun probeUprightDimensions(uri: Uri): Pair<Int, Int>? {
        val orientation = readExifOrientation(uri)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (_: Exception) {
            return null
        }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val rotated = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270
        return if (rotated) opts.outHeight to opts.outWidth else opts.outWidth to opts.outHeight
    }

    private fun decodeUprightBitmap(uri: Uri, maxLongSide: Int): Bitmap? {
        val orientation = readExifOrientation(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
        } catch (_: Exception) {
            return null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        var longest = max(bounds.outWidth, bounds.outHeight)
        while (longest / 2 >= maxLongSide) {
            sampleSize *= 2
            longest /= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (_: Exception) {
            null
        } ?: return null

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

    private fun readExifOrientation(uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun buildPreviewBitmap(acc: IntArray, width: Int, height: Int): Bitmap {
        val step = max(1, max(width, height) / 900)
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
        return Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888).apply {
            setPixels(previewPixels, 0, pw, 0, 0, pw, ph)
        }
    }

    private fun scaleForPreview(src: Bitmap): Bitmap {
        val maxSide = 900
        val w = src.width
        val h = src.height
        val scale = maxSide.toFloat() / max(w, h).toFloat()
        if (scale >= 1f) return src.copy(Bitmap.Config.ARGB_8888, false)
        return Bitmap.createScaledBitmap(
            src,
            (w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1),
            true
        )
    }
}

package org.wisefowl.startrails.astronomy.startrails

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Range
import android.util.Size
import kotlin.math.abs

object CameraInfoProvider {

    fun queryPrimaryBackCamera(context: Context): CameraCapabilities? {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        var selectedId: String? = null
        var selectedChars: CameraCharacteristics? = null

        for (id in manager.cameraIdList) {
            val chars = manager.getCameraCharacteristics(id)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                selectedId = id
                selectedChars = chars
                break
            }
        }

        val cameraId = selectedId ?: return null
        val chars = selectedChars ?: return null

        val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val supportsManual = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)

        val expRange: Range<Long> = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            ?: Range(1_000_000L, 1_000_000_000L)
        val isoRange: Range<Int> = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            ?: Range(100, 3200)

        val minFocusDistance = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f

        val zoomRange: Range<Float> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) ?: Range(1.0f, 4.0f)
        } else {
            Range(1.0f, 4.0f)
        }

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val hasOis = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val previewSizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()

        val captureSize = chooseBestCaptureSize(jpegSizes)
        val previewSize = chooseBestPreviewSize(previewSizes, captureSize)

        return CameraCapabilities(
            cameraId = cameraId,
            sensorOrientation = sensorOrientation,
            minExposureNs = expRange.lower,
            maxExposureNs = expRange.upper,
            minIso = isoRange.lower,
            maxIso = isoRange.upper,
            minFocusDistance = minFocusDistance,
            supportsManualSensor = supportsManual,
            minZoomRatio = zoomRange.lower,
            maxZoomRatio = zoomRange.upper,
            captureSize = captureSize,
            previewSize = previewSize,
            hasOis = hasOis
        )
    }

    /**
     * Picks the largest 4:3 JPEG size <= 13.5 MP (e.g. 4000x3000 or 4032x3024 on Pixels).
     * Avoids 50MP full-res modes that cause multi-second encoding gaps and high RAM usage.
     */
    private fun chooseBestCaptureSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(4000, 3000)
        val maxPixels = 13_500_000L
        val underCap = sizes.filter { it.width.toLong() * it.height.toLong() <= maxPixels }
        val pool = if (underCap.isNotEmpty()) underCap else sizes

        val fourByThree = pool.filter {
            val ratio = it.width.toDouble() / it.height.toDouble()
            abs(ratio - (4.0 / 3.0)) < 0.08
        }
        val preferred = if (fourByThree.isNotEmpty()) fourByThree else pool
        return preferred.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(4000, 3000)
    }

    private fun chooseBestPreviewSize(sizes: List<Size>, targetAspect: Size): Size {
        if (sizes.isEmpty()) return Size(1440, 1080)
        val targetRatio = targetAspect.width.toDouble() / targetAspect.height.toDouble()
        val matching = sizes.filter {
            it.width <= 1920 && it.height <= 1440 &&
                abs((it.width.toDouble() / it.height.toDouble()) - targetRatio) < 0.1
        }
        val pool = if (matching.isNotEmpty()) matching else sizes.filter { it.width <= 1920 }
        return pool.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: sizes.first()
    }
}

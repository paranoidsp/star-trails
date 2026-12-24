package org.wisefowl.startrails.astronomy.startrails

import android.graphics.Bitmap
import android.util.Size

enum class BlendMode(val label: String) {
    LIGHTEN("Lighten"),
    COMET("Comet")
}

enum class CaptureStatus {
    IDLE,
    COUNTDOWN,
    TEST_SHOT,
    CAPTURING,
    SAVING,
    ERROR
}

data class CameraCapabilities(
    val cameraId: String,
    val sensorOrientation: Int,
    val minExposureNs: Long,
    val maxExposureNs: Long,
    val minIso: Int,
    val maxIso: Int,
    val minFocusDistance: Float,
    val supportsManualSensor: Boolean,
    val minZoomRatio: Float,
    val maxZoomRatio: Float,
    val captureSize: Size,
    val previewSize: Size,
    val hasOis: Boolean
) {
    val maxExposureSeconds: Double
        get() = maxExposureNs / 1_000_000_000.0

    val supportsUltrawide: Boolean
        get() = minZoomRatio <= 0.65f
}

data class CaptureSettings(
    val exposureSeconds: Double = 15.0,
    val iso: Int = 800,
    val zoomRatio: Float = 1.0f,
    val focusDistance: Float = 0.0f, // 0.0f = optical infinity in Camera2
    val blendMode: BlendMode = BlendMode.LIGHTEN,
    val startDelaySeconds: Int = 5,
    val durationMinutes: Int = 0, // 0 = continuous until manually stopped
    val saveIndividualFrames: Boolean = false,
    val screenOffKeepUnlocked: Boolean = false
)

data class CaptureState(
    val status: CaptureStatus = CaptureStatus.IDLE,
    val frameCount: Int = 0,
    val countdownRemainingSec: Int = 0,
    val elapsedSeconds: Long = 0L,
    val targetDurationSeconds: Long? = null,
    val currentExposureProgress: Float = 0f,
    val currentExposureRemainingSec: Double = 0.0,
    val previewBitmap: Bitmap? = null,
    val lastSavedLabel: String? = null,
    val lastSavedUri: String? = null,
    val lastSavedFramesFolder: String? = null,
    val statusMessage: String = "Ready",
    val errorMessage: String? = null
)

package org.wisefowl.startrails

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.view.Surface
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.math.max

class CaptureService : Service() {

    companion object {
        private const val CHANNEL_ID = "startrails_capture"
        private const val NOTIFICATION_ID = 4201
        private const val CHECKPOINT_EVERY_N_FRAMES = 5
    }

    inner class LocalBinder : Binder() {
        fun getService(): CaptureService = this@CaptureService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stackDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private lateinit var cameraThread: HandlerThread
    private lateinit var cameraHandler: Handler
    private lateinit var stacker: StarTrailStacker
    private var wakeLock: PowerManager.WakeLock? = null

    private var capabilities: CameraCapabilities? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null

    private var currentSettings: CaptureSettings = CaptureSettings()
    private var activeCaptureJob: Job? = null
    private var pendingFrameDeferred: CompletableDeferred<ByteArray>? = null
    private var pendingStackJob: Job? = null

    private val _state = MutableStateFlow(CaptureState())
    val state: StateFlow<CaptureState> = _state.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        cameraThread = HandlerThread("StarTrailsCamera").apply { start() }
        cameraHandler = Handler(cameraThread.looper)
        stacker = StarTrailStacker(applicationContext)
        capabilities = CameraInfoProvider.queryPrimaryBackCamera(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        stopCaptureAndSave()
        closeCamera()
        releaseWakeLock()
        serviceScope.cancel()
        stackDispatcher.close()
        cameraThread.quitSafely()
        super.onDestroy()
    }

    fun getCapabilities(): CameraCapabilities? {
        if (capabilities == null) {
            capabilities = CameraInfoProvider.queryPrimaryBackCamera(this)
        }
        return capabilities
    }

    fun updateSettings(settings: CaptureSettings) {
        currentSettings = settings
        if (_state.value.status == CaptureStatus.IDLE && previewSurface != null) {
            updateLivePreviewRequest()
        }
    }

    fun attachPreviewSurface(surface: Surface) {
        previewSurface = surface
        if (_state.value.status == CaptureStatus.IDLE) {
            serviceScope.launch {
                openCameraAndStartPreview()
            }
        }
    }

    fun detachPreviewSurface() {
        previewSurface = null
        if (_state.value.status == CaptureStatus.IDLE) {
            closeCamera()
        }
    }

    fun clearPreviewOverlay() {
        if (_state.value.status == CaptureStatus.IDLE) {
            _state.value = _state.value.copy(
                previewBitmap = null,
                statusMessage = "Live viewfinder"
            )
            if (previewSurface != null) {
                serviceScope.launch { openCameraAndStartPreview() }
            }
        }
    }

    fun takeTestShot(settings: CaptureSettings) {
        if (_state.value.status != CaptureStatus.IDLE) return
        currentSettings = settings
        activeCaptureJob?.cancel()
        activeCaptureJob = serviceScope.launch {
            val caps = getCapabilities()
            if (caps == null) {
                _state.value = _state.value.copy(
                    status = CaptureStatus.ERROR,
                    errorMessage = "No back camera found"
                )
                return@launch
            }
            _state.value = _state.value.copy(
                status = CaptureStatus.TEST_SHOT,
                statusMessage = "Taking test shot...",
                errorMessage = null,
                currentExposureProgress = 0f,
                currentExposureRemainingSec = settings.exposureSeconds
            )
            try {
                ensureCameraOpen(caps, includePreview = false)
                val exposureSec = clampExposureSeconds(settings.exposureSeconds, caps)
                val tickerJob = launchExposureTicker(exposureSec)
                val jpeg = captureSingleManualFrame(caps, settings)
                tickerJob.cancel()

                if (jpeg != null) {
                    val preview = stacker.decodePreviewFromJpeg(jpeg)
                    _state.value = _state.value.copy(
                        status = CaptureStatus.IDLE,
                        previewBitmap = preview,
                        currentExposureProgress = 1f,
                        currentExposureRemainingSec = 0.0,
                        statusMessage = "Test shot done (${formatExp(exposureSec)}, ISO ${clampIso(settings.iso, caps)})"
                    )
                } else {
                    _state.value = _state.value.copy(
                        status = CaptureStatus.IDLE,
                        errorMessage = "Test shot timed out or failed",
                        statusMessage = "Test shot failed"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    status = CaptureStatus.IDLE,
                    errorMessage = e.message ?: "Test shot error",
                    statusMessage = "Test shot error"
                )
            }
        }
    }

    fun startStarTrails(settings: CaptureSettings) {
        if (_state.value.status == CaptureStatus.CAPTURING ||
            _state.value.status == CaptureStatus.COUNTDOWN
        ) return

        currentSettings = settings
        activeCaptureJob?.cancel()
        activeCaptureJob = serviceScope.launch {
            val caps = getCapabilities()
            if (caps == null) {
                _state.value = _state.value.copy(
                    status = CaptureStatus.ERROR,
                    errorMessage = "No back camera found"
                )
                return@launch
            }

            acquireWakeLock()
            promoteToForeground("Preparing star trails...")

            try {
                // Start delay countdown so GorillaPod vibrations settle
                if (settings.startDelaySeconds > 0) {
                    for (sec in settings.startDelaySeconds downTo 1) {
                        _state.value = _state.value.copy(
                            status = CaptureStatus.COUNTDOWN,
                            countdownRemainingSec = sec,
                            statusMessage = "Hold steady — starting in ${sec}s...",
                            errorMessage = null,
                            previewBitmap = null
                        )
                        updateNotification("Starting in ${sec}s...")
                        delay(1000L)
                    }
                }

                stacker.resetSession()
                ensureCameraOpen(caps, includePreview = false)

                val startTimeMs = System.currentTimeMillis()
                val maxDurationMs = if (settings.durationMinutes > 0) {
                    settings.durationMinutes * 60_000L
                } else {
                    Long.MAX_VALUE
                }
                val exposureSec = clampExposureSeconds(settings.exposureSeconds, caps)

                _state.value = _state.value.copy(
                    status = CaptureStatus.CAPTURING,
                    frameCount = 0,
                    elapsedSeconds = 0L,
                    countdownRemainingSec = 0,
                    lastSavedLabel = null,
                    statusMessage = "Capturing frame 1..."
                )

                var framesCaptured = 0
                while (isActive) {
                    val elapsedMs = System.currentTimeMillis() - startTimeMs
                    if (elapsedMs >= maxDurationMs && framesCaptured > 0) {
                        break
                    }

                    val elapsedSec = elapsedMs / 1000L
                    _state.value = _state.value.copy(
                        elapsedSeconds = elapsedSec,
                        statusMessage = "Exposing frame ${framesCaptured + 1} (${formatExp(exposureSec)})..."
                    )
                    updateNotification("Frame ${framesCaptured + 1} • ${formatDuration(elapsedSec)}")

                    val tickerJob = launchExposureTicker(exposureSec, startTimeMs)
                    val jpegBytes = captureSingleManualFrame(caps, settings)
                    tickerJob.cancel()

                    if (jpegBytes == null) {
                        // Brief recovery pause and continue loop
                        delay(500L)
                        continue
                    }

                    framesCaptured++
                    val frameIndex = framesCaptured
                    val shouldCheckpoint = (frameIndex == 1 || frameIndex % CHECKPOINT_EVERY_N_FRAMES == 0)

                    // Stack on serviceScope so stopping capture still lets the last captured frame finish stacking
                    val prevJob = pendingStackJob
                    pendingStackJob = serviceScope.launch(stackDispatcher) {
                        prevJob?.join()
                        val preview = stacker.addFrame(
                            jpegBytes = jpegBytes,
                            blendMode = settings.blendMode,
                            saveIndividualFrame = settings.saveIndividualFrames
                        )
                        var savedPath = _state.value.lastSavedLabel
                        if (shouldCheckpoint) {
                            stacker.saveStackedOutput()?.let { savedPath = it }
                        }
                        val nowElapsed = (System.currentTimeMillis() - startTimeMs) / 1000L
                        _state.value = _state.value.copy(
                            frameCount = stacker.getFrameCount(),
                            elapsedSeconds = nowElapsed,
                            previewBitmap = preview ?: _state.value.previewBitmap,
                            lastSavedLabel = savedPath
                        )
                    }
                }
            } catch (e: CancellationException) {
                // Normal stop requested by user
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    errorMessage = e.message ?: "Capture error"
                )
            } finally {
                finalizeAndSaveSession()
            }
        }
    }

    fun stopCaptureAndSave() {
        pendingFrameDeferred?.cancel()
        try {
            captureSession?.abortCaptures()
        } catch (_: Exception) {
        }
        activeCaptureJob?.cancel()
        activeCaptureJob = null
    }

    private suspend fun finalizeAndSaveSession() = withContext(NonCancellable) {
        _state.value = _state.value.copy(
            status = CaptureStatus.SAVING,
            statusMessage = "Finalizing & saving star trails..."
        )
        updateNotification("Saving final star trails...")

        try {
            pendingStackJob?.join()
        } catch (_: Exception) {
        }

        val totalFrames = stacker.getFrameCount()
        val savedPath = if (totalFrames > 0) {
            try {
                withContext(stackDispatcher) {
                    stacker.saveStackedOutput()
                }
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        _state.value = _state.value.copy(
            status = CaptureStatus.IDLE,
            currentExposureProgress = 0f,
            currentExposureRemainingSec = 0.0,
            lastSavedLabel = savedPath ?: _state.value.lastSavedLabel,
            statusMessage = when {
                savedPath != null -> "Saved $totalFrames frames to $savedPath"
                totalFrames == 0 -> "Stopped (0 frames captured)"
                else -> "Stopped (save failed)"
            }
        )

        stopForegroundCompat()
        releaseWakeLock()

        if (totalFrames == 0 && previewSurface != null) {
            openCameraAndStartPreview()
        }
    }

    private fun launchExposureTicker(exposureSec: Double, sessionStartMs: Long? = null): Job {
        return serviceScope.launch {
            val frameStart = System.currentTimeMillis()
            val totalMs = (exposureSec * 1000.0).toLong().coerceAtLeast(250L)
            while (isActive) {
                val now = System.currentTimeMillis()
                val doneMs = now - frameStart
                val progress = (doneMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                val remaining = max(0.0, (totalMs - doneMs) / 1000.0)
                val elapsedSec = sessionStartMs?.let { (now - it) / 1000L } ?: _state.value.elapsedSeconds
                _state.value = _state.value.copy(
                    currentExposureProgress = progress,
                    currentExposureRemainingSec = remaining,
                    elapsedSeconds = elapsedSec
                )
                delay(200L)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openCameraAndStartPreview() {
        val caps = getCapabilities() ?: return
        val surface = previewSurface ?: return
        try {
            ensureCameraOpen(caps, includePreview = true)
            updateLivePreviewRequest()
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                errorMessage = "Camera preview error: ${e.message}"
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun ensureCameraOpen(caps: CameraCapabilities, includePreview: Boolean) {
        closeSessionOnly()

        if (cameraDevice == null) {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val opened = CompletableDeferred<CameraDevice>()
            manager.openCamera(caps.cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    opened.complete(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                    if (!opened.isCompleted) {
                        opened.completeExceptionally(IllegalStateException("Camera disconnected"))
                    }
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    if (!opened.isCompleted) {
                        opened.completeExceptionally(IllegalStateException("Camera error $error"))
                    }
                }
            }, cameraHandler)
            cameraDevice = opened.await()
        }

        if (imageReader == null) {
            imageReader = ImageReader.newInstance(
                caps.captureSize.width,
                caps.captureSize.height,
                ImageFormat.JPEG,
                2
            ).apply {
                setOnImageAvailableListener({ reader ->
                    val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        pendingFrameDeferred?.complete(bytes)
                    } finally {
                        image.close()
                    }
                }, cameraHandler)
            }
        }

        val surfaces = mutableListOf<Surface>()
        if (includePreview && previewSurface != null) {
            surfaces.add(previewSurface!!)
        }
        surfaces.add(imageReader!!.surface)

        val sessionDeferred = CompletableDeferred<CameraCaptureSession>()
        @Suppress("DEPRECATION")
        cameraDevice!!.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                sessionDeferred.complete(session)
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                sessionDeferred.completeExceptionally(IllegalStateException("Failed to configure capture session"))
            }
        }, cameraHandler)

        captureSession = sessionDeferred.await()
    }

    private fun updateLivePreviewRequest() {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = previewSurface ?: return
        val caps = capabilities ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                set(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    currentSettings.focusDistance.coerceIn(0f, caps.minFocusDistance)
                )
                set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    set(
                        CaptureRequest.CONTROL_ZOOM_RATIO,
                        currentSettings.zoomRatio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio)
                    )
                }
            }
            session.setRepeatingRequest(builder.build(), null, cameraHandler)
        } catch (_: Exception) {
        }
    }

    private suspend fun captureSingleManualFrame(
        caps: CameraCapabilities,
        settings: CaptureSettings
    ): ByteArray? {
        val device = cameraDevice ?: return null
        val session = captureSession ?: return null
        val reader = imageReader ?: return null

        val exposureNs = (clampExposureSeconds(settings.exposureSeconds, caps) * 1_000_000_000.0).toLong()
            .coerceIn(caps.minExposureNs, caps.maxExposureNs)
        val iso = clampIso(settings.iso, caps)
        val focusDist = settings.focusDistance.coerceIn(0f, caps.minFocusDistance)
        val zoom = settings.zoomRatio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio)

        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            addTarget(reader.surface)
            // Keep CONTROL_MODE_AUTO so color correction/AWB pipeline stays active,
            // while locking AE (shutter+ISO), AF (focus), and AWB (Daylight) manually.
            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT)

            set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs)
            set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDist)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
            }

            // Disable OIS and EIS on tripod to prevent micro-drift / wavy star trails
            if (caps.hasOis) {
                set(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
                )
            }
            set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )

            set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
            set(CaptureRequest.HOT_PIXEL_MODE, CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY)
            set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)
            set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            set(CaptureRequest.JPEG_ORIENTATION, caps.sensorOrientation)
        }.build()

        val deferred = CompletableDeferred<ByteArray>()
        pendingFrameDeferred = deferred

        session.capture(request, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureFailed(
                session: CameraCaptureSession,
                request: CaptureRequest,
                failure: CaptureFailure
            ) {
                if (!deferred.isCompleted) {
                    deferred.completeExceptionally(
                        IllegalStateException("Capture failed: reason=${failure.reason}")
                    )
                }
            }

            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                // Image bytes arrive via ImageReader callback
            }
        }, cameraHandler)

        val timeoutMs = ((exposureNs / 1_000_000L) + 25_000L).coerceAtLeast(30_000L)
        return try {
            withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
        } catch (_: Exception) {
            null
        } finally {
            if (pendingFrameDeferred === deferred) {
                pendingFrameDeferred = null
            }
        }
    }

    private fun closeSessionOnly() {
        try {
            captureSession?.stopRepeating()
        } catch (_: Exception) {
        }
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null
    }

    private fun closeCamera() {
        closeSessionOnly()
        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null
    }

    private fun clampExposureSeconds(requested: Double, caps: CameraCapabilities): Double {
        val minSec = caps.minExposureNs / 1_000_000_000.0
        val maxSec = caps.maxExposureNs / 1_000_000_000.0
        return requested.coerceIn(minSec, maxSec)
    }

    private fun clampIso(requested: Int, caps: CameraCapabilities): Int {
        return requested.coerceIn(caps.minIso, caps.maxIso)
    }

    private fun formatExp(sec: Double): String {
        return if (sec >= 1.0) {
            if (sec % 1.0 == 0.0) "${sec.toInt()}s" else String.format("%.1fs", sec)
        } else {
            String.format("%.2fs", sec)
        }
    }

    private fun formatDuration(totalSec: Long): String {
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Star Trails Capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active star trails photography session"
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_star)
            .setContentTitle("StarTrails Active")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun promoteToForeground(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StarTrails::CaptureLock").apply {
            acquire(6 * 60 * 60 * 1000L) // 6-hour safety ceiling
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }
}

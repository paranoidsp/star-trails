package org.wisefowl.startrails.astronomy.startrails

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.wisefowl.startrails.R
import org.wisefowl.startrails.astronomy.redlight.RedFilterService
import org.wisefowl.startrails.util.PathOpener
import kotlin.math.min

class StarTrailsActivity : AppCompatActivity() {

    private lateinit var mainContent: LinearLayout
    private lateinit var topHudContainer: LinearLayout
    private lateinit var bottomActionBar: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var textureView: TextureView
    private lateinit var stackedImageView: ImageView
    private lateinit var tvCameraCaps: TextView
    private lateinit var btnLiveView: Button
    private lateinit var btnHistory: Button
    private lateinit var btnRedFilter: Button
    private lateinit var btnStealth: Button
    private lateinit var redFilterBar: LinearLayout
    private lateinit var tvRedFilterLevel: TextView
    private lateinit var seekRedFilter: SeekBar
    private lateinit var tvCountdownBig: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvCounters: TextView
    private lateinit var exposureProgress: ProgressBar
    private lateinit var tvSavedPath: TextView

    private lateinit var lensGroup: LinearLayout
    private lateinit var blendGroup: LinearLayout
    private lateinit var shutterGroup: LinearLayout
    private lateinit var isoGroup: LinearLayout
    private lateinit var delayGroup: LinearLayout
    private lateinit var durationGroup: LinearLayout
    private lateinit var tvShutterLabel: TextView
    private lateinit var tvIsoLabel: TextView
    private lateinit var tvFocusLabel: TextView
    private lateinit var tvDurationLabel: TextView
    private lateinit var btnInfinity: Button
    private lateinit var seekFocus: SeekBar
    private lateinit var cbSaveFrames: CheckBox
    private lateinit var cbScreenOffKeepUnlocked: CheckBox
    private lateinit var btnTestShot: Button
    private lateinit var btnStartStop: Button

    private lateinit var stealthOverlay: FrameLayout
    private lateinit var stealthTextGroup: LinearLayout
    private lateinit var tvStealthStats: TextView

    private var captureService: CaptureService? = null
    private var isBound = false
    private var previewSurface: Surface? = null
    private var capabilities: CameraCapabilities? = null
    private var settings = CaptureSettings()

    private val uiHandler = Handler(Looper.getMainLooper())
    private val hideStealthHintRunnable = Runnable {
        stealthTextGroup.visibility = View.GONE
    }
    private var isScreenOffMode = false
    private var autoBlackoutArmedForSession = false
    private var lastObservedStatus = CaptureStatus.IDLE
    private var lastStealthTapMs = 0L
    private var pendingRedFilterEnable = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val camGranted = grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (camGranted) {
            startAndBindService()
        } else {
            Toast.makeText(this, "Camera permission is required for Star Trails", Toast.LENGTH_LONG).show()
        }
    }

    private val historyLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val blendName = data.getStringExtra(CaptureHistoryActivity.EXTRA_BLEND_MODE)
        val blendMode = BlendMode.values().firstOrNull { it.label == blendName } ?: settings.blendMode
        settings = settings.copy(
            exposureSeconds = data.getDoubleExtra(CaptureHistoryActivity.EXTRA_EXPOSURE_SEC, settings.exposureSeconds),
            iso = data.getIntExtra(CaptureHistoryActivity.EXTRA_ISO, settings.iso),
            zoomRatio = data.getFloatExtra(CaptureHistoryActivity.EXTRA_ZOOM_RATIO, settings.zoomRatio),
            focusDistance = data.getFloatExtra(CaptureHistoryActivity.EXTRA_FOCUS_DISTANCE, settings.focusDistance),
            blendMode = blendMode,
            startDelaySeconds = data.getIntExtra(CaptureHistoryActivity.EXTRA_START_DELAY, settings.startDelaySeconds),
            durationMinutes = data.getIntExtra(CaptureHistoryActivity.EXTRA_DURATION_MIN, settings.durationMinutes),
            saveIndividualFrames = data.getBooleanExtra(CaptureHistoryActivity.EXTRA_SAVE_FRAMES, settings.saveIndividualFrames)
        )
        capabilities?.let { configureControlsForCamera(it) }
        captureService?.updateSettings(settings)
        Toast.makeText(this, "Loaded settings from history", Toast.LENGTH_SHORT).show()
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as CaptureService.LocalBinder
            captureService = binder.getService()
            isBound = true

            captureService?.getCurrentSettings()?.let { saved ->
                settings = saved
            }
            capabilities = captureService?.getCapabilities()
            capabilities?.let { caps ->
                configureControlsForCamera(caps)
            }
            captureService?.updateSettings(settings)
            previewSurface?.let { captureService?.attachPreviewSurface(it) }
            observeServiceState()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            captureService = null
            isBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_star_trails)

        RedFilterService.loadSavedIntensity(this)

        bindViews()
        applySystemBarInsets()
        setupStaticListeners()
        observeRedFilterState()
        setupTextureView()
        requestRequiredPermissions()
    }

    override fun onResume() {
        super.onResume()
        if (pendingRedFilterEnable) {
            pendingRedFilterEnable = false
            if (Settings.canDrawOverlays(this)) {
                RedFilterService.start(this, RedFilterService.intensity.value)
            } else {
                Toast.makeText(this, "Overlay permission not granted", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(hideStealthHintRunnable)
        previewSurface?.release()
        previewSurface = null
        if (isBound) {
            captureService?.detachPreviewSurface()
            unbindService(serviceConnection)
            isBound = false
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isScreenOffMode) {
            hideSystemBars()
        }
    }

    private fun bindViews() {
        mainContent = findViewById(R.id.mainContent)
        topHudContainer = findViewById(R.id.topHudContainer)
        bottomActionBar = findViewById(R.id.bottomActionBar)
        btnBack = findViewById(R.id.btnBack)
        textureView = findViewById(R.id.textureView)
        stackedImageView = findViewById(R.id.stackedImageView)
        tvCameraCaps = findViewById(R.id.tvCameraCaps)
        btnLiveView = findViewById(R.id.btnLiveView)
        btnHistory = findViewById(R.id.btnHistory)
        btnRedFilter = findViewById(R.id.btnRedFilter)
        btnStealth = findViewById(R.id.btnStealth)
        redFilterBar = findViewById(R.id.redFilterBar)
        tvRedFilterLevel = findViewById(R.id.tvRedFilterLevel)
        seekRedFilter = findViewById(R.id.seekRedFilter)
        tvCountdownBig = findViewById(R.id.tvCountdownBig)
        tvStatus = findViewById(R.id.tvStatus)
        tvCounters = findViewById(R.id.tvCounters)
        exposureProgress = findViewById(R.id.exposureProgress)
        tvSavedPath = findViewById(R.id.tvSavedPath)

        lensGroup = findViewById(R.id.lensGroup)
        blendGroup = findViewById(R.id.blendGroup)
        shutterGroup = findViewById(R.id.shutterGroup)
        isoGroup = findViewById(R.id.isoGroup)
        delayGroup = findViewById(R.id.delayGroup)
        durationGroup = findViewById(R.id.durationGroup)
        tvShutterLabel = findViewById(R.id.tvShutterLabel)
        tvIsoLabel = findViewById(R.id.tvIsoLabel)
        tvFocusLabel = findViewById(R.id.tvFocusLabel)
        tvDurationLabel = findViewById(R.id.tvDurationLabel)
        btnInfinity = findViewById(R.id.btnInfinity)
        seekFocus = findViewById(R.id.seekFocus)
        cbSaveFrames = findViewById(R.id.cbSaveFrames)
        cbScreenOffKeepUnlocked = findViewById(R.id.cbScreenOffKeepUnlocked)
        btnTestShot = findViewById(R.id.btnTestShot)
        btnStartStop = findViewById(R.id.btnStartStop)

        stealthOverlay = findViewById(R.id.stealthOverlay)
        stealthTextGroup = findViewById(R.id.stealthTextGroup)
        tvStealthStats = findViewById(R.id.tvStealthStats)
    }

    private fun applySystemBarInsets() {
        val baseBottomPad = (10 * resources.displayMetrics.density).toInt()
        val baseSidePad = (12 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(mainContent) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topHudContainer.setPadding(bars.left, bars.top, bars.right, 0)
            bottomActionBar.setPadding(
                baseSidePad + bars.left,
                baseBottomPad,
                baseSidePad + bars.right,
                baseBottomPad + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(mainContent)
    }

    private fun observeRedFilterState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    RedFilterService.isEnabled.collect { enabled ->
                        renderRedFilterUi(enabled, RedFilterService.intensity.value)
                    }
                }
                launch {
                    RedFilterService.intensity.collect { level ->
                        renderRedFilterUi(RedFilterService.isEnabled.value, level)
                    }
                }
            }
        }
    }

    private fun renderRedFilterUi(enabled: Boolean, level: Int) {
        val activeBg = ContextCompat.getColor(this, R.color.night_red_primary)
        val inactiveBg = ContextCompat.getColor(this, R.color.night_red_subtle)
        val inactiveText = ContextCompat.getColor(this, R.color.night_text_primary)
        btnRedFilter.setBackgroundColor(if (enabled) activeBg else inactiveBg)
        btnRedFilter.setTextColor(if (enabled) Color.BLACK else inactiveText)
        btnRedFilter.text = if (enabled) "RED ON" else "RED"
        redFilterBar.visibility = if (enabled) View.VISIBLE else View.GONE
        tvRedFilterLevel.text = "RED FILTER: $level%"
        val targetProgress = (level - 10).coerceIn(0, 80)
        if (seekRedFilter.progress != targetProgress) {
            seekRedFilter.progress = targetProgress
        }
    }

    private fun setupStaticListeners() {
        btnBack.setOnClickListener {
            finish()
        }

        btnLiveView.setOnClickListener {
            captureService?.clearPreviewOverlay()
        }

        btnHistory.setOnClickListener {
            historyLauncher.launch(Intent(this, CaptureHistoryActivity::class.java))
        }

        btnRedFilter.setOnClickListener {
            if (RedFilterService.isEnabled.value) {
                RedFilterService.stop(this)
            } else if (Settings.canDrawOverlays(this)) {
                RedFilterService.start(this, RedFilterService.intensity.value)
            } else {
                pendingRedFilterEnable = true
                Toast.makeText(
                    this,
                    "Allow 'Display over other apps' for the red light filter",
                    Toast.LENGTH_LONG
                ).show()
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        seekRedFilter.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val level = (progress + 10).coerceIn(10, 90)
                tvRedFilterLevel.text = "RED FILTER: $level%"
                RedFilterService.updateIntensity(this@StarTrailsActivity, level)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnStealth.setOnClickListener {
            setScreenOffMode(true)
        }

        stealthOverlay.setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - lastStealthTapMs < 450L) {
                setScreenOffMode(false)
            } else {
                lastStealthTapMs = now
                showBriefStealthStats()
            }
        }

        btnInfinity.setOnClickListener {
            seekFocus.progress = 0
            settings = settings.copy(focusDistance = 0f)
            updateFocusLabel()
            captureService?.updateSettings(settings)
        }

        seekFocus.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val maxFine = min(capabilities?.minFocusDistance ?: 1.0f, 1.0f)
                val dist = (progress / 100f) * maxFine
                settings = settings.copy(focusDistance = dist)
                updateFocusLabel()
                captureService?.updateSettings(settings)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        cbSaveFrames.setOnCheckedChangeListener { _, isChecked ->
            settings = settings.copy(saveIndividualFrames = isChecked)
            captureService?.updateSettings(settings)
        }

        cbScreenOffKeepUnlocked.setOnCheckedChangeListener { _, isChecked ->
            settings = settings.copy(screenOffKeepUnlocked = isChecked)
            captureService?.updateSettings(settings)
            if (isChecked && captureService?.state?.value?.status == CaptureStatus.CAPTURING) {
                setScreenOffMode(true)
            }
        }

        btnTestShot.setOnClickListener {
            captureService?.takeTestShot(settings)
        }

        btnStartStop.setOnClickListener {
            val status = captureService?.state?.value?.status ?: CaptureStatus.IDLE
            if (status == CaptureStatus.CAPTURING || status == CaptureStatus.COUNTDOWN) {
                autoBlackoutArmedForSession = false
                captureService?.stopCaptureAndSave()
            } else if (status == CaptureStatus.IDLE || status == CaptureStatus.ERROR) {
                autoBlackoutArmedForSession = settings.screenOffKeepUnlocked
                captureService?.startStarTrails(settings)
            }
        }
    }

    private fun setupTextureView() {
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                capabilities?.previewSize?.let { sz ->
                    st.setDefaultBufferSize(sz.width, sz.height)
                }
                previewSurface?.release()
                previewSurface = Surface(st)
                captureService?.attachPreviewSurface(previewSurface!!)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                captureService?.detachPreviewSurface()
                previewSurface?.release()
                previewSurface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    private fun requestRequiredPermissions() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            startAndBindService()
        }
    }

    private fun startAndBindService() {
        val intent = Intent(this, CaptureService::class.java)
        startService(intent)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun configureControlsForCamera(caps: CameraCapabilities) {
        val mp = (caps.captureSize.width.toLong() * caps.captureSize.height.toLong()) / 1_000_000.0
        val maxExpStr = formatExp(caps.maxExposureSeconds)
        val oisText = if (caps.hasOis) "OIS Off" else "No OIS"
        tvCameraCaps.text = String.format(
            "%.1fMP • Max %s • %s",
            mp, maxExpStr, oisText
        )

        // Clamp settings to actual camera hardware limits
        val clampedExp = min(settings.exposureSeconds, caps.maxExposureSeconds).coerceAtLeast(1.0)
        val clampedIso = settings.iso.coerceIn(caps.minIso, caps.maxIso)
        settings = settings.copy(
            exposureSeconds = clampedExp,
            iso = clampedIso,
            zoomRatio = settings.zoomRatio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio)
        )

        val lensOptions = mutableListOf<Pair<String, Float>>()
        if (caps.supportsUltrawide) {
            lensOptions.add("0.5x UW" to caps.minZoomRatio)
        }
        lensOptions.add("1x Main" to 1.0f.coerceIn(caps.minZoomRatio, caps.maxZoomRatio))
        val selectedZoom = lensOptions.minByOrNull { kotlin.math.abs(it.second - settings.zoomRatio) }?.second
            ?: lensOptions.last().second
        settings = settings.copy(zoomRatio = selectedZoom)
        populateChipRow(lensGroup, lensOptions, selectedZoom) { zoom ->
            settings = settings.copy(zoomRatio = zoom)
            captureService?.updateSettings(settings)
        }

        populateChipRow(
            blendGroup,
            listOf("Lighten" to BlendMode.LIGHTEN, "Comet" to BlendMode.COMET),
            settings.blendMode
        ) { mode ->
            settings = settings.copy(blendMode = mode)
            captureService?.updateSettings(settings)
        }

        val rawShutters = listOf(1.0, 2.0, 4.0, 8.0, 12.0, 15.0, 20.0, 30.0)
        val validShutters = rawShutters.filter { it <= caps.maxExposureSeconds + 0.05 }.toMutableList()
        if (validShutters.isEmpty() || caps.maxExposureSeconds - validShutters.last() > 0.5) {
            validShutters.add(caps.maxExposureSeconds)
        }
        val selectedExp = validShutters.minByOrNull { kotlin.math.abs(it - settings.exposureSeconds) }
            ?: validShutters.last()
        settings = settings.copy(exposureSeconds = selectedExp)
        tvShutterLabel.text = "SHUTTER: ${formatExp(selectedExp)} (device max ${formatExp(caps.maxExposureSeconds)})"

        populateChipRow(
            shutterGroup,
            validShutters.map { formatExp(it) to it },
            selectedExp
        ) { sec ->
            settings = settings.copy(exposureSeconds = sec)
            tvShutterLabel.text = "SHUTTER: ${formatExp(sec)} (device max ${formatExp(caps.maxExposureSeconds)})"
            captureService?.updateSettings(settings)
        }

        val isoCandidates = listOf(200, 400, 800, 1600, 3200, 6400)
            .filter { it in caps.minIso..caps.maxIso }
            .ifEmpty { listOf(caps.minIso, caps.maxIso) }
        val selectedIso = isoCandidates.minByOrNull { kotlin.math.abs(it - settings.iso) } ?: isoCandidates.first()
        settings = settings.copy(iso = selectedIso)
        tvIsoLabel.text = "ISO: $selectedIso"
        populateChipRow(
            isoGroup,
            isoCandidates.map { it.toString() to it },
            selectedIso
        ) { iso ->
            settings = settings.copy(iso = iso)
            tvIsoLabel.text = "ISO: $iso"
            captureService?.updateSettings(settings)
        }

        populateChipRow(
            delayGroup,
            listOf("0s" to 0, "3s" to 3, "5s" to 5, "10s" to 10),
            settings.startDelaySeconds
        ) { sec ->
            settings = settings.copy(startDelaySeconds = sec)
        }

        renderDurationChips()

        val maxFine = min(caps.minFocusDistance, 1.0f).coerceAtLeast(0.01f)
        seekFocus.progress = ((settings.focusDistance / maxFine) * 100f).toInt().coerceIn(0, 100)
        cbSaveFrames.isChecked = settings.saveIndividualFrames
        cbScreenOffKeepUnlocked.isChecked = settings.screenOffKeepUnlocked
        updateFocusLabel()
    }

    private fun renderDurationChips() {
        val presets = listOf(
            "∞" to 0,
            "15m" to 15,
            "30m" to 30,
            "1h" to 60,
            "2h" to 120
        )
        val presetValues = presets.map { it.second }.toSet()
        val isCustom = settings.durationMinutes !in presetValues
        val customSentinel = -1
        val customLabel = if (isCustom) formatDurationMinutes(settings.durationMinutes) else "Custom"
        val items = presets + (customLabel to customSentinel)
        val selectedValue = if (isCustom) customSentinel else settings.durationMinutes

        tvDurationLabel.text = "DURATION: ${formatDurationMinutes(settings.durationMinutes)}"

        populateChipRow(durationGroup, items, selectedValue) { mins ->
            if (mins == customSentinel) {
                showCustomDurationDialog()
            } else {
                settings = settings.copy(durationMinutes = mins)
                captureService?.updateSettings(settings)
                renderDurationChips()
            }
        }
    }

    private fun showCustomDurationDialog() {
        val dp = resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val gap = (12 * dp).toInt()

        val initialTotal = if (settings.durationMinutes > 0) settings.durationMinutes else 45
        val initHours = initialTotal / 60
        val initMins = initialTotal % 60

        val textPrimary = ContextCompat.getColor(this, R.color.night_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.night_text_secondary)
        val surfaceBg = ContextCompat.getColor(this, R.color.night_surface)
        val inputBg = ContextCompat.getColor(this, R.color.night_surface_elevated)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceBg)
            setPadding(pad, pad, pad, pad / 2)
        }

        val hintText = TextView(this).apply {
            text = "Set total capture duration (0h 0m for continuous ∞)"
            textSize = 12f
            setTextColor(textSecondary)
        }
        container.addView(hintText)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = gap
            }
        }

        fun makeField(labelText: String, initialValue: Int): Pair<LinearLayout, EditText> {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val lbl = TextView(this).apply {
                text = labelText
                textSize = 11f
                setTextColor(textSecondary)
            }
            val input = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(initialValue.toString())
                setSelection(text.length)
                setTextColor(textPrimary)
                setHintTextColor(textSecondary)
                setBackgroundColor(inputBg)
                setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (4 * dp).toInt()
                }
            }
            col.addView(lbl)
            col.addView(input)
            return col to input
        }

        val (hoursCol, etHours) = makeField("HOURS (0–24)", initHours)
        val (minsCol, etMinutes) = makeField("MINUTES (0–59)", initMins)
        (hoursCol.layoutParams as LinearLayout.LayoutParams).marginEnd = gap
        row.addView(hoursCol)
        row.addView(minsCol)
        container.addView(row)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Custom Duration")
            .setView(container)
            .setPositiveButton("Set") { _, _ ->
                val hours = etHours.text.toString().toIntOrNull()?.coerceIn(0, 24) ?: 0
                val mins = etMinutes.text.toString().toIntOrNull()?.coerceIn(0, 59) ?: 0
                val totalMinutes = (hours * 60 + mins).coerceIn(0, 24 * 60)
                settings = settings.copy(durationMinutes = totalMinutes)
                captureService?.updateSettings(settings)
                renderDurationChips()
            }
            .setNegativeButton("Cancel") { _, _ ->
                renderDurationChips()
            }
            .setOnCancelListener {
                renderDurationChips()
            }
            .create()

        dialog.setOnShowListener {
            dialog.window?.decorView?.setBackgroundColor(surfaceBg)
            dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.setTextColor(textPrimary)
            val accent = ContextCompat.getColor(this, R.color.night_red_bright)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(accent)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(textSecondary)
        }
        dialog.show()
    }

    private fun formatDurationMinutes(minutes: Int): String {
        if (minutes <= 0) return "∞"
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    private fun <T> populateChipRow(
        container: LinearLayout,
        items: List<Pair<String, T>>,
        initialSelected: T,
        onSelect: (T) -> Unit
    ) {
        container.removeAllViews()
        var currentSelected = initialSelected
        val buttons = mutableListOf<Pair<Button, T>>()

        fun refreshStyles() {
            val activeBg = ContextCompat.getColor(this, R.color.night_red_primary)
            val inactiveBg = ContextCompat.getColor(this, R.color.night_red_subtle)
            val activeText = Color.BLACK
            val inactiveText = ContextCompat.getColor(this, R.color.night_text_primary)
            for ((btn, value) in buttons) {
                val isSelected = value == currentSelected
                btn.setBackgroundColor(if (isSelected) activeBg else inactiveBg)
                btn.setTextColor(if (isSelected) activeText else inactiveText)
            }
        }

        val lpMargin = (4 * resources.displayMetrics.density).toInt()
        val padH = (10 * resources.displayMetrics.density).toInt()
        val heightPx = (32 * resources.displayMetrics.density).toInt()

        for ((label, value) in items) {
            val btn = Button(this).apply {
                text = label
                textSize = 11f
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                setPadding(padH, 0, padH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    heightPx
                ).apply {
                    marginEnd = lpMargin
                }
                setOnClickListener {
                    currentSelected = value
                    refreshStyles()
                    onSelect(value)
                }
            }
            buttons.add(btn to value)
            container.addView(btn)
        }
        refreshStyles()
    }

    private fun updateFocusLabel() {
        val d = settings.focusDistance
        tvFocusLabel.text = if (d <= 0.005f) {
            "FOCUS: ∞ Infinity (0.00)"
        } else {
            String.format("FOCUS: Manual (%.2f diopters)", d)
        }
    }

    private fun observeServiceState() {
        val service = captureService ?: return
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                service.state.collect { st ->
                    renderState(st)
                }
            }
        }
    }

    private fun renderState(st: CaptureState) {
        // Automatically turn off OLED screen (while unlocked) once capture begins if armed
        if (st.status == CaptureStatus.CAPTURING &&
            lastObservedStatus != CaptureStatus.CAPTURING &&
            autoBlackoutArmedForSession &&
            settings.screenOffKeepUnlocked
        ) {
            autoBlackoutArmedForSession = false
            setScreenOffMode(true)
        }
        lastObservedStatus = st.status

        val busy = st.status == CaptureStatus.CAPTURING ||
            st.status == CaptureStatus.COUNTDOWN ||
            st.status == CaptureStatus.TEST_SHOT ||
            st.status == CaptureStatus.SAVING

        if (st.previewBitmap != null) {
            stackedImageView.setImageBitmap(st.previewBitmap)
            stackedImageView.visibility = View.VISIBLE
            btnLiveView.visibility = if (st.status == CaptureStatus.IDLE) View.VISIBLE else View.GONE
        } else {
            stackedImageView.visibility = View.GONE
            btnLiveView.visibility = View.GONE
        }

        if (st.status == CaptureStatus.COUNTDOWN && st.countdownRemainingSec > 0) {
            tvCountdownBig.text = st.countdownRemainingSec.toString()
            tvCountdownBig.visibility = View.VISIBLE
        } else {
            tvCountdownBig.visibility = View.GONE
        }

        val remText = if (st.status == CaptureStatus.CAPTURING || st.status == CaptureStatus.TEST_SHOT) {
            String.format(" • %.1fs left", st.currentExposureRemainingSec)
        } else {
            ""
        }
        tvStatus.text = (st.errorMessage ?: st.statusMessage) + remText
        val timeText = if (st.targetDurationSeconds != null) {
            "${formatDuration(st.elapsedSeconds)} / ${formatDuration(st.targetDurationSeconds)}"
        } else {
            formatDuration(st.elapsedSeconds)
        }
        val counterText = "${st.frameCount} frames • $timeText"
        tvCounters.text = counterText
        tvStealthStats.text = "$counterText\n${st.statusMessage}"

        exposureProgress.progress = (st.currentExposureProgress * 1000f).toInt().coerceIn(0, 1000)

        if (st.lastSavedLabel != null) {
            PathOpener.styleAsLink(tvSavedPath, "Saved: ${st.lastSavedLabel}") {
                val uriStr = st.lastSavedUri
                if (uriStr != null) {
                    PathOpener.openImage(this, Uri.parse(uriStr))
                } else {
                    PathOpener.openFolder(this, "Pictures/StarTrails")
                }
            }
            tvSavedPath.visibility = View.VISIBLE
        } else {
            tvSavedPath.visibility = View.GONE
        }

        btnTestShot.isEnabled = !busy
        btnTestShot.alpha = if (busy) 0.35f else 1.0f

        when (st.status) {
            CaptureStatus.CAPTURING, CaptureStatus.COUNTDOWN -> {
                btnStartStop.isEnabled = true
                btnStartStop.text = "STOP & SAVE"
                btnStartStop.setBackgroundColor(ContextCompat.getColor(this, R.color.night_red_bright))
            }
            CaptureStatus.SAVING -> {
                btnStartStop.isEnabled = false
                btnStartStop.text = "SAVING..."
            }
            CaptureStatus.TEST_SHOT -> {
                btnStartStop.isEnabled = false
                btnStartStop.text = "EXPOSING..."
            }
            else -> {
                btnStartStop.isEnabled = true
                btnStartStop.text = "START TRAILS"
                btnStartStop.setBackgroundColor(ContextCompat.getColor(this, R.color.night_red_primary))
            }
        }
    }

    private fun setScreenOffMode(enabled: Boolean) {
        isScreenOffMode = enabled
        uiHandler.removeCallbacks(hideStealthHintRunnable)
        stealthTextGroup.visibility = View.GONE
        stealthOverlay.visibility = if (enabled) View.VISIBLE else View.GONE

        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
            hideSystemBars()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            showSystemBars()
        }
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun showBriefStealthStats() {
        uiHandler.removeCallbacks(hideStealthHintRunnable)
        stealthTextGroup.visibility = View.VISIBLE
        uiHandler.postDelayed(hideStealthHintRunnable, 2500L)
    }

    private fun formatExp(sec: Double): String {
        return if (sec >= 1.0) {
            if (sec % 1.0 < 0.05) "${sec.toInt()}s" else String.format("%.1fs", sec)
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
}

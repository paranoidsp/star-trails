package org.wisefowl.startrails.astronomy.lab

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.wisefowl.startrails.R
import org.wisefowl.startrails.util.PathOpener
import java.util.Locale

class StackTimelapseActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PRELOAD_FOLDER = "extra_preload_folder"
    }

    private lateinit var labRoot: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private lateinit var bottomActionBar: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var ivPreview: ImageView
    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var outputLinksContainer: LinearLayout
    private lateinit var tvOutputFileLink: TextView
    private lateinit var tvOutputFolderLink: TextView

    private lateinit var btnPickCaptureFolder: Button
    private lateinit var btnPickAnyFolder: Button
    private lateinit var btnPickImages: Button
    private lateinit var tvSourceSummary: TextView
    private lateinit var tvSourceFolderLink: TextView
    private lateinit var rangeContainer: LinearLayout
    private lateinit var etStartFrame: EditText
    private lateinit var etEndFrame: EditText
    private lateinit var tvDurationEstimate: TextView

    private lateinit var modeGroup: LinearLayout
    private lateinit var blendSection: LinearLayout
    private lateinit var blendStyleGroup: LinearLayout
    private lateinit var videoSection: LinearLayout
    private lateinit var fpsGroup: LinearLayout
    private lateinit var resolutionGroup: LinearLayout
    private lateinit var btnProcess: Button

    private var loadedImages: List<SourceImage> = emptyList()
    private var loadedSourceFolderPath: String? = null
    private var config = LabJobConfig()
    private var activeJob: Job? = null

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            loadImagesFromTree(treeUri)
        }
    }

    private val imagesPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            loadImagesFromUris(uris)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_stack_timelapse)

        bindViews()
        applySystemBarInsets()
        setupOptionChips()
        setupListeners()
        updateBuildButtonState()

        val preloadFolder = intent.getStringExtra(EXTRA_PRELOAD_FOLDER)
        if (!preloadFolder.isNullOrBlank()) {
            loadImagesFromMediaStoreFolder(preloadFolder)
        }
    }

    override fun onDestroy() {
        activeJob?.cancel()
        super.onDestroy()
    }

    private fun bindViews() {
        labRoot = findViewById(R.id.labRoot)
        topBar = findViewById(R.id.topBar)
        contentContainer = findViewById(R.id.contentContainer)
        bottomActionBar = findViewById(R.id.bottomActionBar)
        btnBack = findViewById(R.id.btnBack)
        ivPreview = findViewById(R.id.ivPreview)
        tvStatus = findViewById(R.id.tvStatus)
        progressBar = findViewById(R.id.progressBar)
        outputLinksContainer = findViewById(R.id.outputLinksContainer)
        tvOutputFileLink = findViewById(R.id.tvOutputFileLink)
        tvOutputFolderLink = findViewById(R.id.tvOutputFolderLink)

        btnPickCaptureFolder = findViewById(R.id.btnPickCaptureFolder)
        btnPickAnyFolder = findViewById(R.id.btnPickAnyFolder)
        btnPickImages = findViewById(R.id.btnPickImages)
        tvSourceSummary = findViewById(R.id.tvSourceSummary)
        tvSourceFolderLink = findViewById(R.id.tvSourceFolderLink)
        rangeContainer = findViewById(R.id.rangeContainer)
        etStartFrame = findViewById(R.id.etStartFrame)
        etEndFrame = findViewById(R.id.etEndFrame)
        tvDurationEstimate = findViewById(R.id.tvDurationEstimate)

        modeGroup = findViewById(R.id.modeGroup)
        blendSection = findViewById(R.id.blendSection)
        blendStyleGroup = findViewById(R.id.blendStyleGroup)
        videoSection = findViewById(R.id.videoSection)
        fpsGroup = findViewById(R.id.fpsGroup)
        resolutionGroup = findViewById(R.id.resolutionGroup)
        btnProcess = findViewById(R.id.btnProcess)
    }

    private fun applySystemBarInsets() {
        val dp = resources.displayMetrics.density
        val padH = (16 * dp).toInt()
        val padTop = (14 * dp).toInt()
        val padBottom = (12 * dp).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(labRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topBar.setPadding(padH + bars.left, padTop + bars.top, padH + bars.right, padTop)
            contentContainer.setPadding(padH + bars.left, (6 * dp).toInt(), padH + bars.right, (16 * dp).toInt())
            bottomActionBar.setPadding(padH + bars.left, padBottom, padH + bars.right, padBottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(labRoot)
    }

    private fun setupOptionChips() {
        populateChipRow(
            modeGroup,
            LabOutputMode.values().map { it.label to it },
            config.outputMode
        ) { mode ->
            config = config.copy(outputMode = mode)
            syncModeSections()
            updateDurationEstimate()
            updateBuildButtonState()
        }

        populateChipRow(
            blendStyleGroup,
            StackStyle.values().map { it.label to it },
            config.stackStyle
        ) { style ->
            config = config.copy(stackStyle = style)
        }

        populateChipRow(
            fpsGroup,
            listOf("15 fps" to 15, "24 fps" to 24, "30 fps" to 30, "60 fps" to 60),
            config.fps
        ) { fps ->
            config = config.copy(fps = fps)
            updateDurationEstimate()
        }

        populateChipRow(
            resolutionGroup,
            VideoResolution.values().map { it.label to it },
            config.resolution
        ) { res ->
            config = config.copy(resolution = res)
        }

        syncModeSections()
    }

    private fun syncModeSections() {
        val showBlend = config.outputMode == LabOutputMode.STAR_TRAILS_JPEG ||
            config.outputMode == LabOutputMode.GROWING_TRAILS_MP4
        val showVideo = config.outputMode == LabOutputMode.TIMELAPSE_MP4 ||
            config.outputMode == LabOutputMode.GROWING_TRAILS_MP4
        blendSection.visibility = if (showBlend) View.VISIBLE else View.GONE
        videoSection.visibility = if (showVideo) View.VISIBLE else View.GONE
    }

    private fun setupListeners() {
        btnBack.setOnClickListener { finish() }

        btnPickCaptureFolder.setOnClickListener {
            showCaptureFolderDialog()
        }

        btnPickAnyFolder.setOnClickListener {
            folderPickerLauncher.launch(null)
        }

        btnPickImages.setOnClickListener {
            imagesPickerLauncher.launch(arrayOf("image/*"))
        }

        val rangeWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateDurationEstimate()
            }
        }
        etStartFrame.addTextChangedListener(rangeWatcher)
        etEndFrame.addTextChangedListener(rangeWatcher)

        btnProcess.setOnClickListener {
            if (activeJob?.isActive == true) {
                activeJob?.cancel()
            } else {
                startProcessing()
            }
        }
    }

    private fun showCaptureFolderDialog() {
        lifecycleScope.launch {
            val folders = withContext(Dispatchers.IO) {
                ImageSourceLoader.discoverCaptureFolders(this@StackTimelapseActivity)
            }
            if (folders.isEmpty()) {
                Toast.makeText(
                    this@StackTimelapseActivity,
                    "No Star Trails capture folders found yet. Enable 'Save individual frames' in Star Trails, or use FOLDER / IMAGES.",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }

            val labels = folders.map { "${it.displayTitle}  (${it.frameCount} frames)" }.toTypedArray()
            val surfaceBg = ContextCompat.getColor(this@StackTimelapseActivity, R.color.night_surface)
            val textPrimary = ContextCompat.getColor(this@StackTimelapseActivity, R.color.night_text_primary)
            val textSecondary = ContextCompat.getColor(this@StackTimelapseActivity, R.color.night_text_secondary)

            val dialog = AlertDialog.Builder(this@StackTimelapseActivity)
                .setTitle("Select Capture Folder")
                .setItems(labels) { _, which ->
                    loadImagesFromMediaStoreFolder(folders[which].relativePath)
                }
                .setNegativeButton("Cancel", null)
                .create()

            dialog.setOnShowListener {
                dialog.window?.decorView?.setBackgroundColor(surfaceBg)
                dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.setTextColor(textPrimary)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(textSecondary)
            }
            dialog.show()
        }
    }

    private fun loadImagesFromMediaStoreFolder(relativePath: String) {
        tvStatus.text = "Scanning $relativePath..."
        lifecycleScope.launch {
            val images = withContext(Dispatchers.IO) {
                ImageSourceLoader.loadFromMediaStoreFolder(this@StackTimelapseActivity, relativePath)
            }
            applyLoadedImages(images, sourceFolder = relativePath)
        }
    }

    private fun loadImagesFromTree(treeUri: Uri) {
        tvStatus.text = "Scanning selected folder..."
        lifecycleScope.launch {
            val images = withContext(Dispatchers.IO) {
                ImageSourceLoader.loadFromDocumentTree(this@StackTimelapseActivity, treeUri)
            }
            val relPath = ImageSourceLoader.extractRelativePathFromTree(treeUri)
            applyLoadedImages(images, sourceFolder = relPath)
        }
    }

    private fun loadImagesFromUris(uris: List<Uri>) {
        tvStatus.text = "Loading ${uris.size} selected images..."
        lifecycleScope.launch {
            val images = withContext(Dispatchers.IO) {
                ImageSourceLoader.loadFromUris(this@StackTimelapseActivity, uris)
            }
            applyLoadedImages(images, sourceFolder = null)
        }
    }

    private fun applyLoadedImages(images: List<SourceImage>, sourceFolder: String?) {
        loadedImages = images
        loadedSourceFolderPath = sourceFolder
        outputLinksContainer.visibility = View.GONE

        if (images.isEmpty()) {
            tvSourceSummary.text = "No images found in selection"
            tvSourceFolderLink.visibility = View.GONE
            rangeContainer.visibility = View.GONE
            tvStatus.text = "No images loaded."
            ivPreview.visibility = View.GONE
            updateBuildButtonState()
            return
        }

        val first = images.first().displayName
        val last = images.last().displayName
        tvSourceSummary.text = "${images.size} images loaded ($first → $last)"

        if (!sourceFolder.isNullOrBlank()) {
            PathOpener.styleAsLink(tvSourceFolderLink, "Open source folder: $sourceFolder/") {
                PathOpener.openFolder(this, sourceFolder)
            }
            tvSourceFolderLink.visibility = View.VISIBLE
        } else {
            tvSourceFolderLink.visibility = View.GONE
        }

        etStartFrame.setText("1")
        etEndFrame.setText(images.size.toString())
        rangeContainer.visibility = View.VISIBLE
        tvStatus.text = "Ready (${images.size} frames). Choose an output mode and tap Build."
        updateDurationEstimate()
        updateBuildButtonState()
    }

    private fun getSelectedSlice(): List<SourceImage> {
        if (loadedImages.isEmpty()) return emptyList()
        val maxIdx = loadedImages.size
        val start = (etStartFrame.text.toString().toIntOrNull() ?: 1).coerceIn(1, maxIdx)
        val end = (etEndFrame.text.toString().toIntOrNull() ?: maxIdx).coerceIn(start, maxIdx)
        return loadedImages.subList(start - 1, end)
    }

    private fun updateDurationEstimate() {
        val count = getSelectedSlice().size
        if (count <= 0) {
            tvDurationEstimate.text = ""
            return
        }
        val isVideo = config.outputMode != LabOutputMode.STAR_TRAILS_JPEG
        tvDurationEstimate.text = if (isVideo) {
            val sec = count.toDouble() / config.fps.toDouble()
            String.format(Locale.US, "%df • %.1fs video", count, sec)
        } else {
            "$count frames"
        }
    }

    private fun startProcessing() {
        val slice = getSelectedSlice()
        if (slice.isEmpty()) {
            Toast.makeText(this, "Pick images or a folder first", Toast.LENGTH_SHORT).show()
            return
        }

        val jobConfig = config
        outputLinksContainer.visibility = View.GONE
        progressBar.visibility = View.VISIBLE
        progressBar.progress = 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        activeJob = lifecycleScope.launch {
            updateBuildButtonState(running = true)
            try {
                val processor = MediaLabProcessor(applicationContext)
                val result = withContext(Dispatchers.Default) {
                    processor.process(slice, jobConfig) { prog ->
                        runOnUiThread {
                            tvStatus.text = prog.message
                            val pct = ((prog.currentFrame.toFloat() / prog.totalFrames.coerceAtLeast(1)) * 1000f)
                                .toInt()
                                .coerceIn(0, 1000)
                            progressBar.progress = pct
                            if (prog.previewBitmap != null) {
                                ivPreview.setImageBitmap(prog.previewBitmap)
                                ivPreview.visibility = View.VISIBLE
                            }
                        }
                    }
                }

                progressBar.progress = 1000
                tvStatus.text = "Done! Saved ${result.frameCount} frames."
                showOutputLinks(result)
            } catch (_: CancellationException) {
                tvStatus.text = "Cancelled."
            } catch (e: Exception) {
                tvStatus.text = "Error: ${e.message ?: "Processing failed"}"
            } finally {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activeJob = null
                updateBuildButtonState(running = false)
            }
        }
    }

    private fun showOutputLinks(result: LabOutputResult) {
        val actionVerb = if (result.isVideo) "Open video" else "Open image"
        PathOpener.styleAsLink(tvOutputFileLink, "$actionVerb: ${result.relativePath}") {
            if (result.isVideo) {
                PathOpener.openVideo(this, result.uri)
            } else {
                PathOpener.openImage(this, result.uri)
            }
        }
        PathOpener.styleAsLink(tvOutputFolderLink, "Open folder: ${result.folderPath}/") {
            PathOpener.openFolder(this, result.folderPath)
        }
        outputLinksContainer.visibility = View.VISIBLE
    }

    private fun updateBuildButtonState(running: Boolean = activeJob?.isActive == true) {
        val enabled = running || loadedImages.isNotEmpty()
        btnProcess.isEnabled = enabled
        btnProcess.alpha = if (enabled) 1.0f else 0.4f

        if (running) {
            btnProcess.text = "CANCEL"
            btnProcess.setBackgroundColor(ContextCompat.getColor(this, R.color.night_red_bright))
            btnProcess.setTextColor(Color.BLACK)
        } else {
            btnProcess.text = when (config.outputMode) {
                LabOutputMode.STAR_TRAILS_JPEG -> "BUILD STAR TRAILS (JPG)"
                LabOutputMode.TIMELAPSE_MP4 -> "BUILD TIMELAPSE (MP4)"
                LabOutputMode.GROWING_TRAILS_MP4 -> "BUILD GROWING TRAILS (MP4)"
            }
            btnProcess.setBackgroundColor(ContextCompat.getColor(this, R.color.night_red_primary))
            btnProcess.setTextColor(Color.BLACK)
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
            val inactiveText = ContextCompat.getColor(this, R.color.night_text_primary)
            for ((btn, value) in buttons) {
                val isSelected = value == currentSelected
                btn.setBackgroundColor(if (isSelected) activeBg else inactiveBg)
                btn.setTextColor(if (isSelected) Color.BLACK else inactiveText)
            }
        }

        val dp = resources.displayMetrics.density
        val marginEndPx = (6 * dp).toInt()
        val padH = (10 * dp).toInt()
        val heightPx = (34 * dp).toInt()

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
                    marginEnd = marginEndPx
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
}

package org.wisefowl.startrails.astronomy.startrails

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.wisefowl.startrails.R
import org.wisefowl.startrails.astronomy.lab.StackTimelapseActivity
import org.wisefowl.startrails.util.PathOpener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CaptureHistoryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_EXPOSURE_SEC = "extra_exposure_sec"
        const val EXTRA_ISO = "extra_iso"
        const val EXTRA_ZOOM_RATIO = "extra_zoom_ratio"
        const val EXTRA_FOCUS_DISTANCE = "extra_focus_distance"
        const val EXTRA_BLEND_MODE = "extra_blend_mode"
        const val EXTRA_START_DELAY = "extra_start_delay"
        const val EXTRA_DURATION_MIN = "extra_duration_min"
        const val EXTRA_SAVE_FRAMES = "extra_save_frames"
    }

    private lateinit var historyRoot: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var historyContainer: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var btnClearHistory: Button
    private lateinit var tvHistoryCount: TextView

    private val dateFormatter = SimpleDateFormat("MMM d • HH:mm", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_capture_history)

        historyRoot = findViewById(R.id.historyRoot)
        topBar = findViewById(R.id.topBar)
        historyContainer = findViewById(R.id.historyContainer)
        btnBack = findViewById(R.id.btnBack)
        btnClearHistory = findViewById(R.id.btnClearHistory)
        tvHistoryCount = findViewById(R.id.tvHistoryCount)

        applySystemBarInsets()

        btnBack.setOnClickListener { finish() }
        btnClearHistory.setOnClickListener { confirmClearHistory() }

        renderHistory()
    }

    private fun applySystemBarInsets() {
        val dp = resources.displayMetrics.density
        val padH = (16 * dp).toInt()
        val padV = (14 * dp).toInt()
        val listTop = (8 * dp).toInt()
        val listBottom = (28 * dp).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(historyRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topBar.setPadding(padH + bars.left, padV + bars.top, padH + bars.right, padV)
            historyContainer.setPadding(
                padH + bars.left,
                listTop,
                padH + bars.right,
                listBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(historyRoot)
    }

    private fun renderHistory() {
        val entries = CaptureHistoryStore.loadAll(this)
        historyContainer.removeAllViews()

        tvHistoryCount.text = when (entries.size) {
            0 -> "STAR TRAILS • NO CAPTURES YET"
            1 -> "STAR TRAILS • 1 CAPTURE"
            else -> "STAR TRAILS • ${entries.size} CAPTURES"
        }
        btnClearHistory.visibility = if (entries.isNotEmpty()) View.VISIBLE else View.GONE

        if (entries.isEmpty()) {
            val emptyView = TextView(this).apply {
                text = "Completed and stopped star trail sessions will appear here with their settings, output file, and individual frames folder."
                textSize = 13.5f
                setLineSpacing(0f, 1.35f)
                setTextColor(ContextCompat.getColor(context, R.color.night_text_secondary))
                val pad = (16 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad * 2, pad, pad)
            }
            historyContainer.addView(emptyView)
            return
        }

        val inflater = LayoutInflater.from(this)
        for (entry in entries) {
            val card = inflater.inflate(R.layout.item_capture_history, historyContainer, false)
            bindCard(card, entry)
            historyContainer.addView(card)
        }
    }

    private fun bindCard(card: View, entry: CaptureHistoryEntry) {
        val ivThumb = card.findViewById<ImageView>(R.id.ivThumb)
        val tvDateTime = card.findViewById<TextView>(R.id.tvDateTime)
        val tvFramesDuration = card.findViewById<TextView>(R.id.tvFramesDuration)
        val tvSettingsSummary = card.findViewById<TextView>(R.id.tvSettingsSummary)
        val tvStatusMeta = card.findViewById<TextView>(R.id.tvStatusMeta)
        val tvOutputPath = card.findViewById<TextView>(R.id.tvOutputPath)
        val tvFramesFolder = card.findViewById<TextView>(R.id.tvFramesFolder)
        val btnOpenPhoto = card.findViewById<Button>(R.id.btnOpenPhoto)
        val btnOpenInLab = card.findViewById<Button>(R.id.btnOpenInLab)
        val btnReuseSettings = card.findViewById<Button>(R.id.btnReuseSettings)
        val btnRemoveEntry = card.findViewById<Button>(R.id.btnRemoveEntry)

        tvDateTime.text = dateFormatter.format(Date(entry.startedAtMs))
        tvFramesDuration.text = "${entry.frameCount}f • ${formatDuration(entry.elapsedSeconds)}"

        val focusStr = if (entry.focusDistance <= 0.005f) "∞" else String.format(Locale.US, "%.2fD", entry.focusDistance)
        tvSettingsSummary.text = "${entry.lensLabel} • ${formatExp(entry.exposureSeconds)} • ISO ${entry.iso} • ${entry.blendMode} • $focusStr"

        val targetStr = if (entry.targetDurationMinutes > 0) {
            "Target ${formatDurationMinutes(entry.targetDurationMinutes)}"
        } else {
            "Continuous ∞"
        }
        tvStatusMeta.text = "$targetStr • Delay ${entry.startDelaySeconds}s • ${entry.status}"

        val uriStr = entry.outputUri
        val parsedUri = uriStr?.let { Uri.parse(it) }

        if (entry.outputPath != null) {
            PathOpener.styleAsLink(tvOutputPath, entry.outputPath) {
                if (parsedUri != null) {
                    PathOpener.openImage(this, parsedUri)
                } else {
                    PathOpener.openFolder(this, "Pictures/StarTrails")
                }
            }
            tvOutputPath.visibility = View.VISIBLE
        } else {
            tvOutputPath.visibility = View.GONE
        }

        if (entry.framesFolderPath != null && entry.savedRawFrameCount > 0) {
            val folderPath = entry.framesFolderPath
            PathOpener.styleAsLink(tvFramesFolder, "Frames (${entry.savedRawFrameCount}): $folderPath/") {
                PathOpener.openFolder(this, folderPath)
            }
            tvFramesFolder.visibility = View.VISIBLE
            btnOpenInLab.visibility = View.VISIBLE
            btnOpenInLab.setOnClickListener {
                startActivity(
                    Intent(this, StackTimelapseActivity::class.java).apply {
                        putExtra(StackTimelapseActivity.EXTRA_PRELOAD_FOLDER, folderPath)
                    }
                )
            }
        } else {
            tvFramesFolder.visibility = View.GONE
            btnOpenInLab.visibility = View.GONE
        }

        if (parsedUri != null) {
            btnOpenPhoto.visibility = View.VISIBLE
            loadThumbnailAsync(parsedUri, ivThumb)
            val openClick = View.OnClickListener { PathOpener.openImage(this, parsedUri) }
            btnOpenPhoto.setOnClickListener(openClick)
            ivThumb.setOnClickListener(openClick)
        } else {
            btnOpenPhoto.visibility = View.GONE
        }

        btnReuseSettings.setOnClickListener {
            val data = Intent().apply {
                putExtra(EXTRA_EXPOSURE_SEC, entry.exposureSeconds)
                putExtra(EXTRA_ISO, entry.iso)
                putExtra(EXTRA_ZOOM_RATIO, entry.zoomRatio)
                putExtra(EXTRA_FOCUS_DISTANCE, entry.focusDistance)
                putExtra(EXTRA_BLEND_MODE, entry.blendMode)
                putExtra(EXTRA_START_DELAY, entry.startDelaySeconds)
                putExtra(EXTRA_DURATION_MIN, entry.targetDurationMinutes)
                putExtra(EXTRA_SAVE_FRAMES, entry.savedRawFrameCount > 0)
            }
            setResult(RESULT_OK, data)
            finish()
        }

        btnRemoveEntry.setOnClickListener {
            CaptureHistoryStore.delete(this, entry.id)
            renderHistory()
        }
    }

    private fun loadThumbnailAsync(uri: Uri, target: ImageView) {
        lifecycleScope.launch {
            val bmp: Bitmap? = withContext(Dispatchers.IO) {
                try {
                    contentResolver.loadThumbnail(uri, Size(240, 320), null)
                } catch (_: Exception) {
                    null
                }
            }
            if (bmp != null) {
                target.setImageBitmap(bmp)
            }
        }
    }

    private fun openImageUri(uri: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/jpeg")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Photo is no longer available in Gallery", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmClearHistory() {
        val surfaceBg = ContextCompat.getColor(this, R.color.night_surface)
        val textPrimary = ContextCompat.getColor(this, R.color.night_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.night_text_secondary)
        val accent = ContextCompat.getColor(this, R.color.night_red_bright)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Clear Capture History?")
            .setMessage("This removes history entries from Star Trails. Saved photos in Pictures/StarTrails/ will not be deleted.")
            .setPositiveButton("Clear") { _, _ ->
                CaptureHistoryStore.clear(this)
                renderHistory()
            }
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            dialog.window?.decorView?.setBackgroundColor(surfaceBg)
            dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.setTextColor(textPrimary)
            dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(textSecondary)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(accent)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(textSecondary)
        }
        dialog.show()
    }

    private fun formatExp(sec: Double): String {
        return if (sec >= 1.0) {
            if (sec % 1.0 < 0.05) "${sec.toInt()}s" else String.format(Locale.US, "%.1fs", sec)
        } else {
            String.format(Locale.US, "%.2fs", sec)
        }
    }

    private fun formatDuration(totalSec: Long): String {
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun formatDurationMinutes(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }
}

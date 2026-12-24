package org.wisefowl.startrails.astronomy.redlight

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Full-screen pure #000000 OLED blackout activity that keeps the phone awake and unlocked
 * with system bars hidden (zero lit OLED pixels). Double-tap anywhere to wake without
 * triggering the bright lock screen.
 */
class ScreenOffActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var tvHint: TextView
    private var lastTapMs = 0L

    private val hideHintRunnable = Runnable {
        tvHint.visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            isClickable = true
            isFocusable = true
        }

        tvHint = TextView(this).apply {
            text = "Screen off (unlocked)\nDouble-tap anywhere to wake"
            gravity = Gravity.CENTER
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(0xFF3A0E0E.toInt())
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        root.addView(tvHint)

        root.setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - lastTapMs < 450L) {
                finish()
                overridePendingTransition(0, 0)
            } else {
                lastTapMs = now
                showBriefHint()
            }
        }

        setContentView(root)
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(hideHintRunnable)
        super.onDestroy()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showBriefHint() {
        handler.removeCallbacks(hideHintRunnable)
        tvHint.visibility = View.VISIBLE
        handler.postDelayed(hideHintRunnable, 2200L)
    }
}

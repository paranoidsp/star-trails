package org.wisefowl.startrails

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Twilight-style system-wide red-light screen overlay to preserve dark adaptation
 * across all apps during stargazing.
 */
class RedFilterService : Service() {

    companion object {
        const val ACTION_START = "org.wisefowl.startrails.RED_FILTER_START"
        const val ACTION_UPDATE = "org.wisefowl.startrails.RED_FILTER_UPDATE"
        const val ACTION_STOP = "org.wisefowl.startrails.RED_FILTER_STOP"
        const val EXTRA_INTENSITY = "extra_intensity" // 0..100

        private const val CHANNEL_ID = "startrails_red_filter"
        private const val NOTIFICATION_ID = 4202

        private val _isEnabled = MutableStateFlow(false)
        val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

        private val _intensity = MutableStateFlow(55)
        val intensity: StateFlow<Int> = _intensity.asStateFlow()

        fun start(context: Context, intensity: Int = _intensity.value) {
            val intent = Intent(context, RedFilterService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_INTENSITY, intensity.coerceIn(10, 90))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun updateIntensity(context: Context, intensity: Int) {
            val clamped = intensity.coerceIn(10, 90)
            _intensity.value = clamped
            if (!_isEnabled.value) return
            val intent = Intent(context, RedFilterService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_INTENSITY, clamped)
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, RedFilterService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                removeOverlay()
                _isEnabled.value = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val level = intent.getIntExtra(EXTRA_INTENSITY, _intensity.value).coerceIn(10, 90)
                _intensity.value = level
                overlayView?.setBackgroundColor(computeFilterColor(level))
                if (_isEnabled.value) {
                    updateNotification(level)
                }
            }
            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    _isEnabled.value = false
                    stopSelf()
                    return START_NOT_STICKY
                }
                val level = intent?.getIntExtra(EXTRA_INTENSITY, _intensity.value)?.coerceIn(10, 90)
                    ?: _intensity.value
                _intensity.value = level
                promoteToForeground(level)
                showOrUpdateOverlay(level)
                _isEnabled.value = true
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        removeOverlay()
        _isEnabled.value = false
        super.onDestroy()
    }

    private fun showOrUpdateOverlay(level: Int) {
        val color = computeFilterColor(level)
        if (overlayView != null) {
            overlayView?.setBackgroundColor(color)
            return
        }

        val view = View(this).apply {
            setBackgroundColor(color)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager?.addView(view, params)
            overlayView = view
        } catch (_: Exception) {
            overlayView = null
            _isEnabled.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Exception) {
        }
        overlayView = null
    }

    /**
     * Deep astronomy red filter with progressive dimming as intensity rises.
     */
    private fun computeFilterColor(level: Int): Int {
        // Map 10..90% -> alpha 38..225 (out of 255)
        val alpha = (25 + (level * 2.2f)).toInt().coerceIn(30, 225)
        return Color.argb(alpha, 150, 8, 0)
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Red Light Filter",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "System-wide red night-vision screen filter"
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(level: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, RedFilterService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_star)
            .setContentTitle("Red Light Filter Active ($level%)")
            .setContentText("Night-vision overlay enabled across all apps")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Turn Off", stopPi)
            .build()
    }

    private fun promoteToForeground(level: Int) {
        val notification = buildNotification(level)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(level: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(level))
    }
}

package org.wisefowl.startrails.util

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat

/**
 * Idiomatic Android 13+ (API 33+) one-tap Quick Settings tile installer using
 * [StatusBarManager.requestAddTileService], with a helpful fallback toast on older APIs.
 */
object QsTileInstaller {

    enum class Result {
        ADDED,
        ALREADY_ADDED,
        DECLINED,
        UNSUPPORTED_OR_ERROR
    }

    fun requestAddTile(
        context: Context,
        tileServiceClass: Class<out TileService>,
        tileLabel: String,
        @DrawableRes tileIconRes: Int,
        onResult: ((Result) -> Unit)? = null
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
            if (statusBarManager != null) {
                try {
                    statusBarManager.requestAddTileService(
                        ComponentName(context, tileServiceClass),
                        tileLabel,
                        Icon.createWithResource(context, tileIconRes),
                        ContextCompat.getMainExecutor(context)
                    ) { resultCode ->
                        val mapped = when (resultCode) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> {
                                Toast.makeText(
                                    context,
                                    "$tileLabel tile added to Quick Settings",
                                    Toast.LENGTH_SHORT
                                ).show()
                                Result.ADDED
                            }
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                                Toast.makeText(
                                    context,
                                    "$tileLabel tile is already in Quick Settings",
                                    Toast.LENGTH_SHORT
                                ).show()
                                Result.ALREADY_ADDED
                            }
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> {
                                Result.DECLINED
                            }
                            else -> {
                                Toast.makeText(
                                    context,
                                    "Add $tileLabel via Quick Settings → Edit (pencil icon)",
                                    Toast.LENGTH_LONG
                                ).show()
                                Result.UNSUPPORTED_OR_ERROR
                            }
                        }
                        onResult?.invoke(mapped)
                    }
                    return
                } catch (_: Exception) {
                    // Fall through to manual guidance
                }
            }
        }

        Toast.makeText(
            context,
            "Swipe down twice → Edit (pencil) → drag $tileLabel into Quick Settings",
            Toast.LENGTH_LONG
        ).show()
        onResult?.invoke(Result.UNSUPPORTED_OR_ERROR)
    }
}

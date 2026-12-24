package org.wisefowl.startrails.util

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import org.wisefowl.startrails.MainActivity
import org.wisefowl.startrails.astronomy.redlight.RedFilterTileService
import org.wisefowl.startrails.astronomy.redlight.RedLightActivity

/**
 * Routes long-presses on Star Trails Quick Settings tiles directly to the matching module screen.
 */
class QsTilePreferencesActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val component: ComponentName? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME)
        }

        val targetClass = when (component?.className) {
            RedFilterTileService::class.java.name -> RedLightActivity::class.java
            else -> MainActivity::class.java
        }

        val launch = Intent(this, targetClass).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(launch)
        finish()
    }
}

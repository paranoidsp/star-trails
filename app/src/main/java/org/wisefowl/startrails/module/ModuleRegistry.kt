package org.wisefowl.startrails.module

import android.app.Activity
import androidx.annotation.DrawableRes
import org.wisefowl.startrails.R
import org.wisefowl.startrails.astronomy.lab.StackTimelapseActivity
import org.wisefowl.startrails.astronomy.redlight.RedLightActivity
import org.wisefowl.startrails.astronomy.startrails.StarTrailsActivity

data class AppSection(
    val id: String,
    val title: String,
    val subtitle: String,
    val modules: List<AppModule>
)

data class AppModule(
    val id: String,
    val title: String,
    val subtitle: String,
    @DrawableRes val iconRes: Int,
    val activityClass: Class<out Activity>
)

/**
 * Central registry of astronomy modules shown on the Star Trails home hub.
 */
object ModuleRegistry {

    const val MODULE_STAR_TRAILS = "astronomy_star_trails"
    const val MODULE_STACK_TIMELAPSE = "astronomy_stack_timelapse"
    const val MODULE_RED_LIGHT = "astronomy_red_light"

    val sections: List<AppSection> = listOf(
        AppSection(
            id = "astronomy",
            title = "ASTRONOMY",
            subtitle = "Dark-sky imaging & night-vision tools",
            modules = listOf(
                AppModule(
                    id = MODULE_STAR_TRAILS,
                    title = "Star Trails",
                    subtitle = "Manual Camera2 live-stacked long exposures",
                    iconRes = R.drawable.ic_module_startrails,
                    activityClass = StarTrailsActivity::class.java
                ),
                AppModule(
                    id = MODULE_STACK_TIMELAPSE,
                    title = "Stack & Timelapse",
                    subtitle = "Combine saved frames into trails or MP4 timelapses",
                    iconRes = R.drawable.ic_module_lab,
                    activityClass = StackTimelapseActivity::class.java
                ),
                AppModule(
                    id = MODULE_RED_LIGHT,
                    title = "Red Light Filter",
                    subtitle = "System-wide night-vision overlay across all apps",
                    iconRes = R.drawable.ic_module_redlight,
                    activityClass = RedLightActivity::class.java
                )
            )
        )
    )
}

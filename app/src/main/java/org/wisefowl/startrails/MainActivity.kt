package org.wisefowl.startrails

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.wisefowl.startrails.astronomy.redlight.RedFilterService
import org.wisefowl.startrails.astronomy.startrails.CaptureService
import org.wisefowl.startrails.changelog.ChangelogActivity
import org.wisefowl.startrails.module.AppModule
import org.wisefowl.startrails.module.ModuleRegistry

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: LinearLayout
    private lateinit var headerContainer: LinearLayout
    private lateinit var sectionsContainer: LinearLayout
    private lateinit var tvActiveBadge: TextView
    private lateinit var tvFooterVersion: TextView

    private val statusViews = mutableMapOf<String, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rootContainer = findViewById(R.id.rootContainer)
        headerContainer = findViewById(R.id.headerContainer)
        sectionsContainer = findViewById(R.id.sectionsContainer)
        tvActiveBadge = findViewById(R.id.tvActiveBadge)
        tvFooterVersion = findViewById(R.id.tvFooterVersion)

        applySystemBarInsets()
        renderVersionFooter()
        populateSections()
        observeLiveModuleStates()
    }

    private fun applySystemBarInsets() {
        val dp = resources.displayMetrics.density
        val headerPadH = (20 * dp).toInt()
        val headerPadTop = (18 * dp).toInt()
        val headerPadBottom = (14 * dp).toInt()
        val footerPadH = (20 * dp).toInt()
        val footerPadTop = (12 * dp).toInt()
        val footerPadBottom = (16 * dp).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            headerContainer.setPadding(
                headerPadH + bars.left,
                headerPadTop + bars.top,
                headerPadH + bars.right,
                headerPadBottom
            )
            tvFooterVersion.setPadding(
                footerPadH + bars.left,
                footerPadTop,
                footerPadH + bars.right,
                footerPadBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(rootContainer)
    }

    private fun renderVersionFooter() {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "2.0.0"
        } catch (_: Exception) {
            "2.0.0"
        }
        tvFooterVersion.text = "Star Trails v$versionName  •  Changelog ›"
        tvFooterVersion.setOnClickListener {
            startActivity(Intent(this, ChangelogActivity::class.java))
        }
    }

    private fun populateSections() {
        sectionsContainer.removeAllViews()
        statusViews.clear()
        val inflater = LayoutInflater.from(this)
        val dp = resources.displayMetrics.density

        ModuleRegistry.sections.forEachIndexed { index, section ->
            val titleView = TextView(this).apply {
                text = section.title
                textSize = 12f
                letterSpacing = 0.14f
                setTextColor(ContextCompat.getColor(context, R.color.hub_accent))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = if (index == 0) (4 * dp).toInt() else (20 * dp).toInt()
                }
            }
            sectionsContainer.addView(titleView)

            val subtitleView = TextView(this).apply {
                text = section.subtitle
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.hub_text_muted))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (2 * dp).toInt()
                    bottomMargin = (12 * dp).toInt()
                }
            }
            sectionsContainer.addView(subtitleView)

            for (module in section.modules) {
                addModuleCard(inflater, module)
            }
        }
    }

    private fun addModuleCard(inflater: LayoutInflater, module: AppModule) {
        val card = inflater.inflate(R.layout.item_module_card, sectionsContainer, false)
        card.findViewById<ImageView>(R.id.ivModuleIcon).setImageResource(module.iconRes)
        card.findViewById<TextView>(R.id.tvModuleTitle).text = module.title
        card.findViewById<TextView>(R.id.tvModuleSubtitle).text = module.subtitle
        val statusView = card.findViewById<TextView>(R.id.tvModuleStatus)
        statusViews[module.id] = statusView

        card.setOnClickListener {
            startActivity(Intent(this, module.activityClass))
        }
        sectionsContainer.addView(card)
    }

    private fun observeLiveModuleStates() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    RedFilterService.isEnabled.collect {
                        updateRedLightBadge()
                    }
                }
                launch {
                    RedFilterService.intensity.collect {
                        updateRedLightBadge()
                    }
                }
                launch {
                    CaptureService.activeSummary.collect { summary ->
                        val pill = statusViews[ModuleRegistry.MODULE_STAR_TRAILS]
                        if (summary != null) {
                            pill?.text = summary
                            pill?.visibility = View.VISIBLE
                        } else {
                            pill?.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun updateRedLightBadge() {
        val enabled = RedFilterService.isEnabled.value
        val intensity = RedFilterService.intensity.value
        val pill = statusViews[ModuleRegistry.MODULE_RED_LIGHT]
        if (enabled) {
            val label = "ON • $intensity%"
            pill?.text = label
            pill?.visibility = View.VISIBLE
            tvActiveBadge.text = "RED $intensity%"
            tvActiveBadge.visibility = View.VISIBLE
        } else {
            pill?.visibility = View.GONE
            tvActiveBadge.visibility = View.GONE
        }
    }
}

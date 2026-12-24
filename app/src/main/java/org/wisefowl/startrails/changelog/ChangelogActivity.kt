package org.wisefowl.startrails.changelog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.wisefowl.startrails.R

class ChangelogActivity : AppCompatActivity() {

    private lateinit var changelogRoot: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var releasesContainer: LinearLayout
    private lateinit var btnBack: Button
    private lateinit var tvInstalledVersion: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_changelog)

        changelogRoot = findViewById(R.id.changelogRoot)
        topBar = findViewById(R.id.topBar)
        releasesContainer = findViewById(R.id.releasesContainer)
        btnBack = findViewById(R.id.btnBack)
        tvInstalledVersion = findViewById(R.id.tvInstalledVersion)

        applySystemBarInsets()

        val installedVersion = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
        tvInstalledVersion.text = if (installedVersion.isNotEmpty()) {
            "Installed v$installedVersion"
        } else {
            "Release history"
        }

        btnBack.setOnClickListener { finish() }

        renderReleases(ChangelogParser.loadFromAssets(this), installedVersion)
    }

    private fun applySystemBarInsets() {
        val dp = resources.displayMetrics.density
        val padH = (16 * dp).toInt()
        val padV = (14 * dp).toInt()
        val listH = (20 * dp).toInt()
        val listTop = (8 * dp).toInt()
        val listBottom = (28 * dp).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(changelogRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topBar.setPadding(padH + bars.left, padV + bars.top, padH + bars.right, padV)
            releasesContainer.setPadding(
                listH + bars.left,
                listTop,
                listH + bars.right,
                listBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(changelogRoot)
    }

    private fun renderReleases(releases: List<ChangelogRelease>, installedVersion: String) {
        releasesContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val dp = resources.displayMetrics.density

        if (releases.isEmpty()) {
            val emptyView = TextView(this).apply {
                text = "No changelog entries found."
                setTextColor(ContextCompat.getColor(context, R.color.hub_text_secondary))
                textSize = 14f
            }
            releasesContainer.addView(emptyView)
            return
        }

        for (release in releases) {
            val card = inflater.inflate(R.layout.item_changelog_release, releasesContainer, false)
            card.findViewById<TextView>(R.id.tvReleaseVersion).text = "v${release.version}"
            val tvDate = card.findViewById<TextView>(R.id.tvReleaseDate)
            if (!release.date.isNullOrBlank()) {
                tvDate.text = release.date
                tvDate.visibility = View.VISIBLE
            } else {
                tvDate.visibility = View.GONE
            }

            val tvCurrentTag = card.findViewById<TextView>(R.id.tvCurrentTag)
            tvCurrentTag.visibility = if (release.version == installedVersion) View.VISIBLE else View.GONE

            val itemsContainer = card.findViewById<LinearLayout>(R.id.itemsContainer)
            release.items.forEachIndexed { idx, bullet ->
                val itemView = TextView(this).apply {
                    text = "•  $bullet"
                    textSize = 13.5f
                    setLineSpacing(0f, 1.3f)
                    setTextColor(ContextCompat.getColor(context, R.color.hub_text_primary))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (idx > 0) topMargin = (8 * dp).toInt()
                    }
                }
                itemsContainer.addView(itemView)
            }

            releasesContainer.addView(card)
        }
    }
}

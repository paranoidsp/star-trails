package org.wisefowl.startrails.changelog

import android.content.Context

data class ChangelogRelease(
    val version: String,
    val date: String?,
    val items: List<String>
)

object ChangelogParser {

    private val HEADER_REGEX = Regex("""^##\s+\[?v?([0-9]+(?:\.[0-9]+)*)\]?(?:\s*[—–-]\s*(.+))?$""")

    fun loadFromAssets(context: Context): List<ChangelogRelease> {
        val raw = try {
            context.assets.open("CHANGELOG.md").bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            return emptyList()
        }
        return parse(raw)
    }

    fun parse(markdown: String): List<ChangelogRelease> {
        val releases = mutableListOf<ChangelogRelease>()
        var currentVersion: String? = null
        var currentDate: String? = null
        var currentItems = mutableListOf<String>()

        fun flush() {
            val ver = currentVersion ?: return
            releases.add(
                ChangelogRelease(
                    version = ver,
                    date = currentDate,
                    items = currentItems.toList()
                )
            )
        }

        for (rawLine in markdown.lines()) {
            val line = rawLine.trim()
            val headerMatch = HEADER_REGEX.matchEntire(line)
            if (headerMatch != null) {
                flush()
                currentVersion = headerMatch.groupValues[1].trim()
                currentDate = headerMatch.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
                currentItems = mutableListOf()
                continue
            }

            if (currentVersion != null && (line.startsWith("- ") || line.startsWith("* "))) {
                val cleaned = line.drop(2)
                    .replace("**", "")
                    .replace("`", "")
                    .trim()
                if (cleaned.isNotEmpty()) {
                    currentItems.add(cleaned)
                }
            }
        }
        flush()
        return releases
    }
}

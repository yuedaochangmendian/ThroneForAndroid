package io.nekohasekai.sagernet.coui.page

import android.content.Context
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.state.SettingsXml
import java.util.Locale

/** One searchable preference row from a settings page's XML. */
internal data class SettingsSearchEntry(
    val target: SettingsTarget,
    val key: String?,
    val title: String,
    val pageTitle: String,
    val sectionTitle: String?,
    val iconRes: Int?,
    val searchText: String,
)

/** Folds punctuation/case so queries match across hyphenated or spaced forms (`sing-box` / `sing box`). */
internal fun normalizeSettingsSearchText(value: String): String {
    val out = StringBuilder(value.length)
    var pendingSpace = false
    for (ch in value.lowercase(Locale.ROOT)) {
        if (ch.isLetterOrDigit()) {
            if (pendingSpace && out.isNotEmpty()) out.append(' ')
            out.append(ch)
            pendingSpace = false
        } else {
            pendingSpace = true
        }
    }
    return out.toString()
}

internal fun settingsSearchTokens(query: String): List<String> =
    normalizeSettingsSearchText(query).split(' ').filter { it.isNotEmpty() }

internal fun matchesSettingsSearch(tokens: List<String>, normalizedText: String): Boolean =
    tokens.isNotEmpty() && tokens.all { it in normalizedText }

private fun searchableText(vararg parts: String?): String =
    normalizeSettingsSearchText(parts.filterNotNull().joinToString(" "))

internal fun buildSettingsSearchEntries(context: Context): List<SettingsSearchEntry> {
    val entries = ArrayList<SettingsSearchEntry>()
    for (target in SettingsTarget.entries) {
        val xmlRes = target.xmlRes ?: continue
        val pageTitle = context.getString(target.titleRes)
        val sections = SettingsXml.parse(context, xmlRes)
        for (section in sections) {
            val sectionTitle = section.title
            for (row in section.rows) {
                entries += SettingsSearchEntry(
                    target = target,
                    key = row.key,
                    title = row.title,
                    pageTitle = pageTitle,
                    sectionTitle = sectionTitle,
                    iconRes = row.iconRes,
                    searchText = searchableText(
                        pageTitle,
                        sectionTitle,
                        row.title,
                        row.summary,
                        row.key,
                        row.dialogMessage,
                        row.entries.joinToString(" "),
                    ),
                )
            }
        }
    }
    // COUI theme controls live in AppearancePage itself rather than in settings_appearance.xml.
    val appearanceTitle = context.getString(SettingsTarget.Appearance.titleRes)
    val themeTitle = context.getString(R.string.theme)
    fun addAppearance(key: String, title: String, summary: String? = null) {
        entries += SettingsSearchEntry(
            target = SettingsTarget.Appearance,
            key = key,
            title = title,
            pageTitle = appearanceTitle,
            sectionTitle = themeTitle,
            iconRes = null,
            searchText = searchableText(appearanceTitle, themeTitle, title, key, summary),
        )
    }
    addAppearance("night", context.getString(R.string.night_mode))
    addAppearance("dark-style", context.getString(R.string.coui_dark_style))
    addAppearance(
        "monet",
        context.getString(R.string.use_system_theme),
        context.getString(R.string.use_system_theme_summary),
    )
    addAppearance(
        "blur",
        context.getString(R.string.material_blur),
        context.getString(R.string.material_blur_summary),
    )
    addAppearance("language", context.getString(R.string.language))
    return entries
}

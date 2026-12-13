package io.nekohasekai.sagernet.coui

import android.content.Context
import android.util.AttributeSet
import androidx.preference.PreferenceDataStore
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import org.xmlpull.v1.XmlPullParser

/**
 * One settings row parsed from the upstream preference XMLs: the same keys, titles, summaries, entries and
 * defaults the View screens used, rendered as COUI rows bound to the configuration store. The XML stays the
 * single source of truth, so a restored backup and the core keep seeing the same settings.
 */
data class SettingRow(
    val key: String?,
    val kind: Kind,
    val title: String,
    val summary: String?,
    val entries: List<String> = emptyList(),
    val entryValues: List<String> = emptyList(),
    val defaultValue: String? = null,
    val persistent: Boolean = true,
    val fragment: String? = null,
    val dialogMessage: String? = null,
    val dependency: String? = null,
) {
    enum class Kind { SWITCH, MENU, TEXT, LIST_TEXT, ACTION, MULTI, JSON, DNS_SERVER, CATEGORY }
}

/** A settings screen: category headers and their rows, in XML order. */
data class SettingSection(val title: String?, val rows: List<SettingRow>)

object SettingsXml {

    /** The resource package (the namespace), not the applicationId which carries a .debug suffix. */
    private const val RES_PACKAGE = "io.nekohasekai.sagernet"

    /** Parses a preference XML into sections; resolves @string/@array references against [context]. */
    fun parse(context: Context, xmlRes: Int): List<SettingSection> {
        val sections = ArrayList<SettingSection>()
        var currentTitle: String? = null
        var currentRows = ArrayList<SettingRow>()
        fun flush() {
            if (currentRows.isNotEmpty() || currentTitle != null) {
                sections += SettingSection(currentTitle, currentRows)
            }
            currentRows = ArrayList()
        }

        val parser = context.resources.getXml(xmlRes)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val name = parser.name
                when {
                    name == "PreferenceCategory" -> {
                        flush()
                        currentTitle = attr(context, parser, "title")
                    }
                    name == "PreferenceScreen" -> { /* root */ }
                    else -> {
                        val row = parseRow(context, parser, name)
                        if (row != null) currentRows += row
                    }
                }
            }
            event = parser.next()
        }
        flush()
        return sections
    }

    private fun parseRow(context: Context, parser: XmlPullParser, tag: String): SettingRow? {
        val key = attrRaw(parser, "key")
        val title = attr(context, parser, "title") ?: return null
        val summary = attr(context, parser, "summary")
        val entries = attrArray(context, parser, "entries")
        val entryValues = attrArray(context, parser, "entryValues")
        val defaultValue = attrRaw(parser, "defaultValue")
        val persistent = attrRaw(parser, "persistent") != "false"
        val fragment = attrRaw(parser, "fragment")
        val dialogMessage = attr(context, parser, "dialogMessage")
        val dependency = attrRaw(parser, "dependency")

        val kind = when {
            tag == "SwitchPreference" || tag.endsWith("SwitchPreference") -> SettingRow.Kind.SWITCH
            tag.endsWith("SimpleMenuPreference") || tag.endsWith("LongClickListPreference") ||
                tag.endsWith("MTUPreference") || tag.endsWith("UrlTestPreference") -> SettingRow.Kind.MENU
            tag.endsWith("ColorPickerPreference") -> SettingRow.Kind.ACTION
            tag == "MultiSelectListPreference" -> SettingRow.Kind.MULTI
            tag.endsWith("StringListPreference") -> SettingRow.Kind.LIST_TEXT
            tag.endsWith("DnsServerPreference") -> SettingRow.Kind.DNS_SERVER
            tag.endsWith("EditConfigPreference") -> SettingRow.Kind.JSON
            tag.endsWith("WarpEntryPreference") -> SettingRow.Kind.ACTION
            tag == "EditTextPreference" -> SettingRow.Kind.TEXT
            tag == "Preference" -> SettingRow.Kind.ACTION
            else -> SettingRow.Kind.ACTION
        }
        return SettingRow(key, kind, title, summary, entries, entryValues, defaultValue, persistent, fragment, dialogMessage, dependency)
    }

    private fun attrRaw(parser: XmlPullParser, name: String): String? =
        parser.getAttributeValue("http://schemas.android.com/apk/res-auto", name)

    private fun attr(context: Context, parser: XmlPullParser, name: String): String? {
        val raw = attrRaw(parser, name) ?: return null
        return resolveString(context, raw)
    }

    private fun resolveString(context: Context, raw: String): String? {
        if (!raw.startsWith("@")) return raw
        // Compiled XML stores resource references as "@<id>"; source form is "@string/name".
        val ref = raw.removePrefix("@")
        val byId = ref.toIntOrNull()
        if (byId != null) return runCatching { context.getString(byId) }.getOrDefault(raw)
        val res = context.resources.getIdentifier(ref.removePrefix("string/"), "string", RES_PACKAGE)
        return if (res != 0) context.getString(res) else raw
    }

    private fun attrArray(context: Context, parser: XmlPullParser, name: String): List<String> {
        val raw = attrRaw(parser, name) ?: return emptyList()
        if (!raw.startsWith("@")) return emptyList()
        val ref = raw.removePrefix("@")
        val byId = ref.toIntOrNull()
        val id = byId ?: context.resources.getIdentifier(ref.removePrefix("array/"), "array", RES_PACKAGE)
        return if (id != 0) runCatching { context.resources.getStringArray(id).toList() }.getOrDefault(emptyList()) else emptyList()
    }
}

/**
 * The live value of a setting as the COUI row shows it, and the write path. Registry keys decode/encode through
 * [SettingsRegistry]; the Android-only keys (serviceMode, proxyApps, …) read/write the store directly with the
 * XML's default. A change notifies through the store's own listener chain, so the core and the UI both see it.
 */
object SettingValues {

    fun rawValue(key: String, default: String?): String? =
        DataStore.configurationStore.getRaw(key) ?: default ?: SettingsRegistry.defaultOf(key)

    fun boolValue(key: String, default: Boolean): Boolean =
        DataStore.configurationStore.getBoolean(key, default)

    fun setBool(key: String, value: Boolean) = DataStore.configurationStore.putBoolean(key, value)

    fun setRaw(key: String, value: String) = DataStore.configurationStore.putString(key, value)

    /** The menu's selected index for its stored value; -1 when the value is not among the entries. */
    fun menuIndex(row: SettingRow): Int {
        val value = rawValue(row.key ?: return -1, row.defaultValue) ?: ""
        val values = row.entryValues.ifEmpty { row.entries }
        return values.indexOf(value)
    }

    fun menuSummary(row: SettingRow): String? {
        val index = menuIndex(row)
        return if (index >= 0) row.entries.getOrNull(index) else rawValue(row.key ?: return null, row.defaultValue)
    }

    /** A text setting's current value (empty when unset). */
    fun textValue(row: SettingRow): String = rawValue(row.key ?: return "", row.defaultValue) ?: ""

    /** A string-list setting shown one item per line. */
    fun listTextValue(row: SettingRow): String =
        DataStore.configurationStore.getStringList(row.key ?: return "", emptyList()).joinToString("\n")

    fun setListText(key: String, text: String) {
        val items = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        DataStore.configurationStore.putStringList(key, items)
    }
}

/** A Compose-visible revision of the configuration store: bump on any change so rows re-read. */
object SettingsRevision {
    private val _version = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val version: kotlinx.coroutines.flow.StateFlow<Long> = _version
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        DataStore.configurationStore.registerChangeListener(object : OnPreferenceDataStoreChangeListener {
            override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
                _version.value = _version.value + 1
            }
        })
    }
}

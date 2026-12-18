package io.nekohasekai.sagernet.coui.state

import android.content.Context
import androidx.preference.PreferenceDataStore
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
    val jsonRequireObject: Boolean = true,
    val jsonAllowEmpty: Boolean = false,
    /** A multi-select's `@array` default, resolved; the core falls back to the same list when nothing is stored. */
    val defaultValues: List<String> = emptyList(),
    /** The XML row's `app:icon` drawable resource, or null when the row has none (or it cannot be resolved). */
    val iconRes: Int? = null,
) {
    enum class Kind {
        SWITCH, MENU, TEXT, LIST_TEXT, NUMBER, ACTION, MULTI, JSON, DNS_SERVER, URL_TEST, COLOR, CATEGORY
    }
}

/** A settings screen: category headers and their rows, in XML order. */
data class SettingSection(val title: String?, val rows: List<SettingRow>, val key: String? = null)

/** Rows that stand between categories and must not be merged into the preceding one. */
private val SECTION_BREAK_KEYS = setOf("advancedToggle", "groupAdvancedToggle")

// Preference XML stores some references as resource names, so getIdentifier is required to resolve them.
@android.annotation.SuppressLint("DiscouragedApi")
object SettingsXml {

    /** The resource package (the namespace), not the applicationId which carries a .debug suffix. */
    private const val RES_PACKAGE = "io.nekohasekai.sagernet"

    /** Parses a preference XML into sections; resolves @string/@array references against [context]. */
    fun parse(context: Context, xmlRes: Int): List<SettingSection> {
        val sections = ArrayList<SettingSection>()
        var currentTitle: String? = null
        var currentKey: String? = null
        var currentRows = ArrayList<SettingRow>()
        fun flush() {
            if (currentRows.isNotEmpty() || currentTitle != null) {
                sections += SettingSection(currentTitle, currentRows, currentKey)
            }
            currentRows = ArrayList()
            currentKey = null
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
                        currentKey = attrRaw(parser, "key")
                    }
                    name == "PreferenceScreen" -> { /* root */ }
                    else -> {
                        val row = parseRow(context, parser, name)
                        if (row != null) {
                            // A bare Preference between categories (the rule editor's advancedToggle) starts its
                            // own section: left in the previous one, a renderer that treats a toggle section
                            // specially would swallow that category's rows with it.
                            if (row.key != null && row.key in SECTION_BREAK_KEYS) {
                                flush()
                                currentTitle = null
                            }
                            currentRows += row
                        }
                    }
                }
            }
            event = parser.next()
        }
        flush()
        return sections
    }

    private fun parseRow(context: Context, parser: XmlPullParser, tag: String): SettingRow? {
        // Hidden rows (e.g. WireGuard's import-only `system` switch) stay in the XML for desktop compatibility but
        // are not rendered; their saved default lives in the profile JSON parser, so skipping them changes no default.
        val visible = attrRaw(parser, "isPreferenceVisible")
        if (visible == "false" || visible == "0") return null
        val key = attrRaw(parser, "key")
        val title = attr(context, parser, "title") ?: return null
        val summary = attr(context, parser, "summary")
        var entries = attrArray(context, parser, "entries")
        var entryValues = attrArray(context, parser, "entryValues")
        var defaultValue = attrRaw(parser, "defaultValue")
        if (key == "exit_through") {
            val (labels, values) = SettingsBehavior.exitEntries(context)
            entries = labels
            entryValues = values
            if (defaultValue == null) defaultValue = values.firstOrNull()
        }
        val persistent = attrRaw(parser, "persistent") != "false"
        val fragment = attrRaw(parser, "fragment")
        val dialogMessage = attr(context, parser, "dialogMessage")
        val dependency = attrRaw(parser, "dependency")
        val jsonRequireObject = attrRaw(parser, "jsonRequireObject") != "false"
        val jsonAllowEmpty = attrRaw(parser, "jsonAllowEmpty") == "true"
        val iconRes = resolveDrawable(context, attrRaw(parser, "icon"))

        val kind = when {
            tag.endsWith("SwitchPreference") -> SettingRow.Kind.SWITCH
            tag.endsWith("UrlTestPreference") -> SettingRow.Kind.URL_TEST
            tag.endsWith("MTUPreference") ->
                if (SettingsBehavior.isNumeric(key)) SettingRow.Kind.NUMBER else SettingRow.Kind.MENU

            tag.endsWith("SimpleMenuPreference") || tag.endsWith("LongClickListPreference") ->
                SettingRow.Kind.MENU
            tag.endsWith("ColorPickerPreference") -> SettingRow.Kind.COLOR
            tag == "MultiSelectListPreference" -> SettingRow.Kind.MULTI
            tag.endsWith("StringLinesPreference") || tag.endsWith("StringListPreference") ->
                SettingRow.Kind.LIST_TEXT
            tag.endsWith("DnsServerPreference") -> SettingRow.Kind.DNS_SERVER
            tag.endsWith("EditConfigPreference") -> SettingRow.Kind.JSON
            tag.endsWith("WarpEntryPreference") -> SettingRow.Kind.ACTION
            tag == "EditTextPreference" ->
                if (SettingsBehavior.isNumeric(key)) SettingRow.Kind.NUMBER else SettingRow.Kind.TEXT
            tag == "Preference" -> SettingRow.Kind.ACTION
            else -> SettingRow.Kind.ACTION
        }
        return SettingRow(
            key, kind, title, summary, entries, entryValues, defaultValue, persistent, fragment,
            dialogMessage, dependency, jsonRequireObject, jsonAllowEmpty,
            defaultValues = attrArray(context, parser, "defaultValue"),
            iconRes = iconRes,
        )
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

    /**
     * Resolves a preference XML `app:icon` reference to a drawable resource id. Compiled XML stores the
     * reference as `@<id>`; source-form XML uses `@drawable/name`. Anything unreadable resolves to null so a
     * bad icon never hides the row itself.
     */
    private fun resolveDrawable(context: Context, raw: String?): Int? {
        if (raw.isNullOrEmpty() || raw == "@null") return null
        return runCatching {
            val ref = raw.removePrefix("@").removePrefix("?")
            val byId = ref.toIntOrNull()
            if (byId != null) return@runCatching byId.takeIf { it != 0 }
            val name = ref.substringAfterLast('/')
            if (name.isEmpty()) return@runCatching null
            context.resources.getIdentifier(name, "drawable", RES_PACKAGE).takeIf { it != 0 }
        }.getOrNull()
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

    /** Returns null on success, or the reason the switch change was refused (port conflicts). */
    fun setBool(key: String, value: Boolean): String? {
        SettingsBehavior.validateBool(key, value)?.let { return it }
        DataStore.configurationStore.putBoolean(key, value)
        SettingsBehavior.afterBoolWrite(key, value)
        return null
    }

    fun setRaw(key: String, value: String) {
        val normalized = SettingsBehavior.normalize(key, value)
        DataStore.configurationStore.putString(key, normalized)
        SettingsBehavior.afterRawWrite(key, normalized)
    }

    /**
     * A string-set setting (JSON array in the store), used by notification actions and group filters. An absent row
     * reads the XML's `@array` default, which is what the core falls back to — showing an empty selection instead
     * would misreport the effective value.
     */
    fun stringSetValue(row: SettingRow, default: List<String> = emptyList()): Set<String> {
        val key = row.key ?: return emptySet()
        val stored = DataStore.configurationStore.getStringList(key)
        if (stored != null) return stored.toSet()
        return (row.defaultValues.ifEmpty { default }).toSet()
    }

    fun setStringSet(key: String, values: Set<String>) {
        DataStore.configurationStore.putStringSet(key, values.toMutableSet())
        SettingsBehavior.afterStringSetWrite(key)
    }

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
        SettingsBehavior.afterRawWrite(key, text)
    }
}

/** A Compose-visible revision of the configuration store: bump on any change so rows re-read. */
object SettingsRevision {
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version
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

    /** Forces rows to re-read (after a restore rewrote the store directly). */
    fun bump() {
        _version.value = _version.value + 1
    }
}

/**
 * [SettingValues] against an arbitrary store: the routing-rule editor binds its rows to
 * [DataStore.profileCacheStore] with the same keys and defaults the View editor used, and its [SettingRow]s come
 * from the same XML. Additive: the configuration-store helpers above are unchanged.
 */
object StoreValues {

    fun text(store: PreferenceDataStore, key: String, default: String? = null): String =
        store.getString(key, default) ?: default ?: ""

    fun bool(store: PreferenceDataStore, key: String, default: Boolean = false): Boolean =
        store.getBoolean(key, default)

    /** The menu's selected index for the value in [store]; -1 when it is not among the entries. */
    fun menuIndex(store: PreferenceDataStore, row: SettingRow): Int {
        val value = text(store, row.key.orEmpty(), row.defaultValue)
        return row.entryValues.ifEmpty { row.entries }.indexOf(value)
    }

    fun menuSummary(store: PreferenceDataStore, row: SettingRow): String {
        val index = menuIndex(store, row)
        return if (index >= 0) row.entries.getOrNull(index) ?: "" else text(store, row.key.orEmpty(), row.defaultValue)
    }

    /** A newline-separated list value (the store's list format for `List<String>` bindings). */
    fun lines(store: PreferenceDataStore, key: String): List<String> =
        text(store, key).lines().map { it.trim() }.filter { it.isNotEmpty() }
}

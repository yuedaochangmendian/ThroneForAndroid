package io.nekohasekai.sagernet.ui.profile

import io.nekohasekai.sagernet.bg.proto.CoreConfigs
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ktx.toStringPretty
import org.json.JSONObject

/** "Export configuration" of the profile share menu: the core configs the profile would start with, as pretty JSON. */
object ProfileConfigExport {

    /**
     * The config text and a file name for it: the sing-box config
     * (on_menu_export_config_triggered, mainwindow_profiles.cpp:182-229). Reads the database: call it off the
     * main thread.
     */
    fun export(entity: ProxyEntity): Pair<String, String> {
        val result = CoreConfigs.buildMain(entity)
        val text = JSONObject(result.coreConfig).toStringPretty()
        val name = "${entity.displayName()}.json"
        return text to name
    }
}

package io.nekohasekai.sagernet.coui

import io.github.suqi8.coui.kmp.nav.core.NavKey
import kotlinx.serialization.Serializable

/** The app's routes: the settings-home page plus every pushed page. */
@Serializable
sealed interface Route : NavKey {
    @Serializable data object Home : Route

    // 配置
    @Serializable data object Profiles : Route
    @Serializable data object Groups : Route
    @Serializable data class GroupEdit(val groupId: Long = 0L) : Route
    @Serializable data class ProfileEdit(val profileId: Long = 0L, val type: String = "") : Route
    @Serializable data class ProtocolEditCompose(val profileId: Long = 0L, val type: String = "") : Route

    /** The whole-JSON editor of a type with no typed editor (tailscale, unknown types). */
    @Serializable data class RawJsonEdit(val profileId: Long = 0L, val type: String = "") : Route

    /** The in-page JSON editor; [fromRaw] tells RawJsonEdit's path (the JSON is saved there) from a typed one. */
    @Serializable data class JsonEdit(
        val profileId: Long = 0L,
        val type: String = "",
        val fromRaw: Boolean = false,
        /** The editor's unsaved-edits state when it was opened, handed back if the JSON is cancelled. */
        val dirty: Boolean = false,
    ) : Route
    @Serializable data object Scanner : Route
    @Serializable data class ProfileSelect(val purpose: String = "switch") : Route

    // 工具
    @Serializable data object Graphs : Route
    @Serializable data object Logs : Route
    @Serializable data object Dashboard : Route
    @Serializable data object Diagnostics : Route
    @Serializable data object Update : Route
    @Serializable data object TestPanel : Route
    @Serializable data object CoreGroups : Route
    @Serializable data object ServiceChecks : Route
    @Serializable data class RouteTester(val routeId: Long = 0L, val useDraft: Boolean = false) : Route

    // 设置
    @Serializable data object General : Route
    @Serializable data object Appearance : Route
    @Serializable data object Inbound : Route
    @Serializable data object Tun : Route
    @Serializable data object RoutingSettings : Route
    @Serializable data object Dns : Route
    @Serializable data object DnsAdvanced : Route
    @Serializable data object Presets : Route
    @Serializable data object Testing : Route
    @Serializable data object Subscriptions : Route
    @Serializable data object Core : Route
    @Serializable data object Warp : Route
    @Serializable data object Root : Route
    @Serializable data object Backup : Route
    @Serializable data object WebDav : Route
    @Serializable data object About : Route

    // 路由
    @Serializable data object RouteProfiles : Route
    @Serializable data class RouteEdit(val routeId: Long = 0L) : Route
    @Serializable data class RouteRuleEdit(val routeId: Long = 0L, val ruleIndex: Int = -1) : Route
    @Serializable data class RuleAppPicker(val selected: List<String> = emptyList()) : Route
    @Serializable data object PerApp : Route
}

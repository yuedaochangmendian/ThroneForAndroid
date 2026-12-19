package io.nekohasekai.sagernet.coui

import io.github.suqi8.coui.kmp.nav.core.NavKey
import kotlinx.serialization.Serializable

/** The app's routes: the settings-home page plus every pushed page. */
@Serializable
sealed interface Route : NavKey {
    @Serializable data object Home : Route

    // 配置
    @Serializable data class GroupEdit(val groupId: Long = 0L) : Route

    // The protocol-type property must not be called `type`: that is the default class discriminator of
    // kotlinx.serialization's polymorphic encoding of this sealed interface, and a subclass declaring it fails to
    // serialize ("property name that conflicts with JSON class discriminator") when the back stack is saved.

    @Serializable data class ProtocolEditCompose(val profileId: Long = 0L, val protocolType: String = "") : Route

    /** The whole-JSON editor of a type with no typed editor (tailscale, unknown types). */
    @Serializable data class RawJsonEdit(val profileId: Long = 0L, val protocolType: String = "") : Route

    /** The in-page JSON editor; [fromRaw] tells RawJsonEdit's path (the JSON is saved there) from a typed one. */
    @Serializable data class JsonEdit(
        val profileId: Long = 0L,
        val protocolType: String = "",
        val fromRaw: Boolean = false,
        /** The editor's unsaved-edits state when it was opened, handed back if the JSON is cancelled. */
        val dirty: Boolean = false,
    ) : Route
    @Serializable data object Scanner : Route
    @Serializable data object ProfileSelect : Route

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
    @Serializable data class General(val highlightKey: String? = null) : Route
    @Serializable data class Appearance(val highlightKey: String? = null) : Route
    @Serializable data class Inbound(val highlightKey: String? = null) : Route
    @Serializable data class Tun(val highlightKey: String? = null) : Route
    @Serializable data class RoutingSettings(val highlightKey: String? = null) : Route
    @Serializable data class Dns(val highlightKey: String? = null) : Route
    @Serializable data class DnsAdvanced(val highlightKey: String? = null) : Route
    @Serializable data class Presets(val highlightKey: String? = null) : Route
    @Serializable data class Testing(val highlightKey: String? = null) : Route
    @Serializable data class Subscriptions(val highlightKey: String? = null) : Route
    @Serializable data class Core(val highlightKey: String? = null) : Route
    @Serializable data class Warp(val highlightKey: String? = null) : Route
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

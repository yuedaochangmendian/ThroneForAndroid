package io.nekohasekai.sagernet.root

/** Pure state decisions for the root global HTTP proxy (unit-testable without Android). */
object RootProxyState {

    enum class RestoreAction { RESTORE, CLEAR_UNCHANGED, LEAVE_EXTERNAL }

    fun normalize(value: String?): String {
        val text = value?.trim().orEmpty()
        if (text.equals("null", ignoreCase = true) || text == ":0") return ""
        return text
    }

    fun formatProxyValue(host: String, port: Int): String {
        val cleaned = host.trim().removePrefix("[").removeSuffix("]")
        return if (cleaned.contains(':')) "[$cleaned]:$port" else "$cleaned:$port"
    }

    /**
     * Decides what restore does for [current]:
     * - RESTORE when the setting still holds a value this app wrote (the target [appliedValue], a
     *   previously-applied [leftoverValue] from a crash before the latest put, or an empty value
     *   while a non-empty [previous] was saved).
     * - CLEAR_UNCHANGED when the setting already equals [previous]: write-ahead state existed but
     *   the system put never landed (crash window) or it was restored already.
     * - LEAVE_EXTERNAL when another component changed it; never clobber that change.
     */
    fun restoreAction(current: String, appliedValue: String, previous: String, leftoverValue: String = ""): RestoreAction {
        val cur = normalize(current)
        val applied = normalize(appliedValue)
        val prev = normalize(previous)
        val leftover = normalize(leftoverValue)
        if (applied.isNotEmpty() && cur == applied) return RestoreAction.RESTORE
        if (leftover.isNotEmpty() && cur == leftover) return RestoreAction.RESTORE
        if (cur == prev) return RestoreAction.CLEAR_UNCHANGED
        if (cur.isEmpty()) return RestoreAction.RESTORE
        return RestoreAction.LEAVE_EXTERNAL
    }
}

package io.nekohasekai.sagernet.coui.state

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.nekohasekai.sagernet.QuickToggleShortcut
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.utils.QuickShortcutToken

/**
 * The profile cache key holding the whole ExportToJson while the raw JSON editor is open (the upstream
 * `ProfileSettingsActivity.KEY_RAW_JSON`; `JsonEditorActivity` writes it back formatted on Apply).
 */
internal const val PROFILE_RAW_JSON_KEY = "serverRawJson"

/**
 * ProfileSettingsActivity's "Create shortcut": a pinned launcher entry that starts / switches to the profile
 * (QuickToggleShortcut reads the `profile` extra, and reports `shortcut-profile-<id>` back to the system).
 */
internal fun pinProfileShortcut(context: Context, profileId: Long, label: String) {
    if (Build.VERSION.SDK_INT < 26 || profileId <= 0L) return
    val shortcut = ShortcutInfoCompat.Builder(context, "shortcut-profile-$profileId")
        .setShortLabel(label)
        .setLongLabel(label)
        .setIcon(IconCompat.createWithResource(context, R.drawable.ic_qu_shadowsocks_launcher))
        .setIntent(
            QuickShortcutToken.addToIntent(
                context,
                Intent(context, QuickToggleShortcut::class.java).apply {
                    action = Intent.ACTION_MAIN
                    putExtra("profile", profileId)
                },
            )
        )
        .build()
    ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
}

/**
 * A profile whose type this build cannot model (`tailscale`, a type ported later, a hand-written config): the stored
 * JSON goes in and comes back out verbatim, where the typed outbounds would re-export only their known fields.
 */
internal class RawJsonOutbound(type: String, private var json: JsonObject) : Outbound(type) {

    override fun parseFromJson(obj: JsonObject): Boolean {
        json = obj
        return true
    }

    override fun exportToJson(): JsonObject = json
}

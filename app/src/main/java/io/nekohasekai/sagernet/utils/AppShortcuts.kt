package io.nekohasekai.sagernet.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.nekohasekai.sagernet.QuickToggleShortcut
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ui.QuickDisableShortcut
import io.nekohasekai.sagernet.ui.QuickEnableShortcut
import io.nekohasekai.sagernet.coui.MainActivity
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The random token carried by the quick-shortcut intents AppShortcuts publishes. The quick activities are
 * exported (the launcher starts them from a shortcut), so without this token any app could toggle / enable /
 * disable the service by naming the activity. The token is kept in a private app file guarded by a cross-process
 * file lock, because the launcher-facing activities run in the :bg process while the main process publishes the
 * shortcuts. It is never written to public storage or logs.
 */
object QuickShortcutToken {
    const val EXTRA_TOKEN = "io.nekohasekai.sagernet.intent.QUICK_TOKEN"
    private const val LEGACY_PREFS = "quick_shortcut_token"
    private const val LEGACY_KEY = "token"
    private const val FILE = "quick_shortcut_token"

    @Synchronized
    fun get(context: Context): String {
        val app = context.applicationContext
        val file = File(app.filesDir, FILE)
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { raf ->
            raf.channel.lock().use {
                raf.seek(0)
                val bytes = ByteArray(raf.length().coerceAtMost(4096L).toInt())
                raf.readFully(bytes)
                val existing = String(bytes, Charsets.UTF_8).trim()
                if (existing.isNotEmpty()) return existing
                val legacy = app.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
                    .getString(LEGACY_KEY, null)?.trim().orEmpty()
                val token = legacy.ifEmpty {
                    val random = ByteArray(24)
                    SecureRandom().nextBytes(random)
                    random.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                }
                raf.setLength(0)
                raf.seek(0)
                raf.write(token.toByteArray(Charsets.UTF_8))
                raf.channel.force(true)
                return token
            }
        }
    }

    fun addToIntent(context: Context, intent: Intent): Intent =
        intent.putExtra(EXTRA_TOKEN, get(context))

    fun isValid(context: Context, intent: Intent?): Boolean {
        val supplied = intent?.getStringExtra(EXTRA_TOKEN) ?: return false
        val expected = get(context)
        return MessageDigest.isEqual(supplied.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))
    }
}

/**
 * The launcher shortcuts, published at runtime: a static shortcuts.xml can only name one hard-coded package, which
 * breaks every build with another application id. The ids differ from the old static ones, which the system keeps
 * immutable while they stay pinned.
 */
object AppShortcuts {

    fun publish(context: Context) {
        try {
            val shortcuts = listOf(
                shortcut(context, "quick_toggle", R.string.quick_toggle, R.drawable.ic_qu_shadowsocks_launcher,
                    QuickToggleShortcut::class.java),
                shortcut(context, "quick_enable", R.string.quick_enable, R.drawable.ic_qu_shadowsocks_launcher,
                    QuickEnableShortcut::class.java),
                shortcut(context, "quick_disable", R.string.quick_disable, R.drawable.ic_qu_shadowsocks_launcher,
                    QuickDisableShortcut::class.java),
                ShortcutInfoCompat.Builder(context, "quick_scan")
                    .setShortLabel(context.getString(R.string.add_profile_methods_scan_qr_code))
                    .setLongLabel(context.getString(R.string.add_profile_methods_scan_qr_code))
                    .setIcon(IconCompat.createWithResource(context, R.drawable.ic_qu_camera_launcher))
                    .setIntent(
                        QuickShortcutToken.addToIntent(
                            context,
                            MainActivity.scanIntent(context).setAction(Intent.ACTION_MAIN),
                        )
                    )
                    .build()
                    .takeIf { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) },
            ).filterNotNull()
            val token = QuickShortcutToken.get(context)
            val current = ShortcutManagerCompat.getDynamicShortcuts(context)
            val unchanged = current.size == shortcuts.size && shortcuts.all { wanted ->
                current.any { present ->
                    present.id == wanted.id && present.shortLabel == wanted.shortLabel &&
                        present.intent?.getStringExtra(QuickShortcutToken.EXTRA_TOKEN) == token
                }
            }
            if (!unchanged) ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        } catch (e: Exception) {
            Logs.w(e)
        }
    }

    private fun shortcut(context: Context, id: String, label: Int, icon: Int, target: Class<*>) =
        ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(label))
            .setLongLabel(context.getString(label))
            .setIcon(IconCompat.createWithResource(context, icon))
            .setIntent(
                QuickShortcutToken.addToIntent(
                    context,
                    Intent(context, target).setAction(Intent.ACTION_MAIN),
                )
            )
            .build()
}

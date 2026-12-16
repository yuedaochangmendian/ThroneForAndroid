package io.nekohasekai.sagernet.database.backup

import android.content.ContentResolver
import android.net.Uri
import androidx.fragment.app.FragmentActivity
import io.nekohasekai.sagernet.ktx.Logs

// Entry for a .thrbackup opened from outside (VIEW/SEND intents).
object BackupEntry {

    private var pending: Uri? = null

    /**
     * True when [uri] is a readable content URI that starts with the "THRN" magic. The caller (MainActivity)
     * navigates to the Backup page and consumes [takePending] once; this object never relaunches the activity
     * itself, which used to feed the same URI back through ACTION_VIEW forever.
     */
    fun open(activity: FragmentActivity, uri: Uri): Boolean {
        if (uri.scheme?.lowercase() != ContentResolver.SCHEME_CONTENT) return false
        val backup = try {
            activity.contentResolver.openInputStream(uri)?.use { ThrBackup.hasMagic(it) } == true
        } catch (e: Exception) {
            Logs.w("open backup $uri", e)
            false
        }
        if (!backup) return false
        synchronized(this) { pending = uri }
        return true
    }

    /** The URI [open] recorded, once; the activity moves it into its own saved pending-restore state. */
    fun takePending(): Uri? = synchronized(this) { pending.also { pending = null } }

    /** Drops any recorded URI when the import is rejected/dismissed. */
    fun clearPending() = synchronized(this) { pending = null }
}

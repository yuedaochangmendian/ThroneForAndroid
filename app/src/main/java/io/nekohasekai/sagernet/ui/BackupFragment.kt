package io.nekohasekai.sagernet.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Name of a `.thrbackup` file. The old View BackupFragment was replaced by the COUI Backup page; only the shared
 * file-name helper stays because the Compose shell and the upgrade-cleanup flow use it.
 */
object BackupFragment {

    fun fileName(): String = "Throne-backup-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.thrbackup"
}

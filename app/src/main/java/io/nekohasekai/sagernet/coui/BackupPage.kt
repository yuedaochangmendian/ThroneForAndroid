package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.preference.PreferenceCategory

/**
 * Backup & restore: create a .thrbackup via SAF, restore one, and the WebDAV settings entry.
 * The actual IO runs in the activity's result launchers (backupCreate / backupRestore).
 */
@Composable
fun BackupPage(
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onRestore: () -> Unit,
    onWebDav: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CouiPage(
        title = stringResource(R.string.settings_backup),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
    ) {
        item(key = "cat-local") { PreferenceCategory(title = stringResource(R.string.settings_backup)) }
        item(key = "local") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "create") {
                        BasicComponent(title = stringResource(R.string.backup_create), onClick = onCreate)
                    }
                    item(key = "restore") {
                        BasicComponent(title = stringResource(R.string.backup_restore), onClick = onRestore)
                    }
                }
            }
        }
        item(key = "cat-cloud") { PreferenceCategory(title = stringResource(R.string.coui_webdav)) }
        item(key = "cloud") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "webdav") {
                        ArrowPreference(title = stringResource(R.string.webdav_settings), onClick = onWebDav)
                    }
                }
            }
        }
    }
}

package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.SwitchPreference

/**
 * "Add subscription": a COUI dialog with the URL and optional name as text fields and the auto-update
 * switch, the confirm button live-linked to a non-empty URL — the desktop's SubscriptionNewGroup prompt.
 */
@Composable
fun AddSubscriptionDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String, name: String, autoUpdate: Boolean) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var autoUpdate by remember { mutableStateOf(true) }
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = stringResource(R.string.grp_add_subscription),
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                CouiInputField(
                    value = url,
                    onValueChange = { url = it },
                    label = stringResource(R.string.grp_url),
                )
                CouiInputField(
                    value = name,
                    onValueChange = { name = it },
                    label = stringResource(R.string.grp_name),
                )
                SwitchPreference(
                    checked = autoUpdate,
                    onCheckedChange = { autoUpdate = it },
                    title = stringResource(R.string.grp_auto_update),
                )
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = stringResource(android.R.string.cancel), onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok),
                recommended = true,
                enabled = url.isNotBlank(),
                onClick = {
                    val link = url.trim()
                    val groupName = name.trim().ifEmpty { android.net.Uri.parse(link).host.orEmpty() }
                    onConfirm(link, groupName, autoUpdate)
                },
            ),
        )
    }
}

/** A plain single-line COUI text field for the dialog body (InputPreference draws a whole row). */
@Composable
private fun CouiInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        label = label,
        singleLine = true,
        showClearButton = true,
    )
}

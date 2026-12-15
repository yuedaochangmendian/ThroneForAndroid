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
import io.nekohasekai.sagernet.coui.kit.KitDialog
import io.nekohasekai.sagernet.coui.kit.KitTextField
import io.nekohasekai.sagernet.coui.kit.SwitchPreference
import io.nekohasekai.sagernet.coui.kit.kitAction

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
    KitDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.grp_add_subscription),
        confirmAction = kitAction(
            text = stringResource(android.R.string.ok),
            primary = true,
            enabled = url.isNotBlank(),
            onClick = {
                val link = url.trim()
                val groupName = name.trim().ifEmpty { android.net.Uri.parse(link).host.orEmpty() }
                onConfirm(link, groupName, autoUpdate)
            },
        ),
        dismissAction = kitAction(stringResource(android.R.string.cancel), onDismiss),
    ) {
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
    }
}

/** A plain single-line COUI text field for the dialog body (InputPreference draws a whole row). */
@Composable
private fun CouiInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
) {
    KitTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        singleLine = true,
        showClearButton = true,
    )
}

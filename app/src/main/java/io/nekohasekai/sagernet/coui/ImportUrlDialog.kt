package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.itos.coui.textfield.TextField
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.KitDialog
import io.nekohasekai.sagernet.coui.kit.kitAction

/** Import from a URL: the official single-input dialog, the confirm button live-linked to a non-empty URL. */
@Composable
fun ImportUrlDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    KitDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.import_url),
        confirmAction = kitAction(
            text = stringResource(android.R.string.ok),
            primary = true,
            enabled = url.isNotBlank(),
            onClick = { onConfirm(url.trim()) },
        ),
        dismissAction = kitAction(stringResource(android.R.string.cancel), onDismiss),
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            TextField(
                value = url,
                onValueChange = { url = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                title = stringResource(R.string.grp_url),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        }
    }
}

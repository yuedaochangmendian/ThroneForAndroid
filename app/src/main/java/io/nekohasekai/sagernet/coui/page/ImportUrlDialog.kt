package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayInputDialog
import io.nekohasekai.sagernet.coui.ui.panelBlur
import io.nekohasekai.sagernet.R

/** Import from a URL: the official single-input dialog, the confirm button live-linked to a non-empty URL. */
@Composable
fun ImportUrlDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayInputDialog(
        show = true,
        value = url,
        onValueChange = { url = it },
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = stringResource(R.string.import_url),
        label = stringResource(R.string.grp_url),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        negative = DialogButtonBarAction(text = stringResource(android.R.string.cancel), onClick = onDismiss),
        positive = DialogButtonBarAction(
            text = stringResource(android.R.string.ok),
            recommended = true,
            enabled = url.isNotBlank(),
            onClick = { onConfirm(url.trim()) },
        ),
        onDismissRequest = onDismiss,
    )
}

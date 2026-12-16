package io.nekohasekai.sagernet.coui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.layout.ListDialogItem
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.overlay.OverlayListDialog
import io.github.suqi8.coui.kmp.overlay.OverlaySecurityDialog
import io.nekohasekai.sagernet.R

/** A message dialog with cancel / confirm capsule buttons, blurred with the page backdrop. No cancel button when [cancelText] is null. */
@Composable
fun CouiConfirmDialog(
    show: Boolean,
    title: String,
    summary: String? = null,
    confirmText: String,
    cancelText: String? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = show,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = title,
        summary = summary,
        onDismissRequest = onDismiss,
    ) {
        val negative = cancelText?.let { DialogButtonBarAction(text = it, onClick = onDismiss) }
        if (destructive) {
            DialogButtonBar(
                negative = negative,
                positive = null,
                neutral = DialogButtonBarAction(text = confirmText, onClick = onConfirm),
            )
        } else {
            DialogButtonBar(
                negative = negative,
                positive = DialogButtonBarAction(text = confirmText, recommended = true, onClick = onConfirm),
            )
        }
    }
}

/** A single-choice list dialog (menus, pickers), blurred with the page backdrop. */
@Composable
fun CouiChoiceDialog(
    show: Boolean,
    title: String,
    items: List<String>,
    summaries: List<String?> = emptyList(),
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayListDialog(
        show = show,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = title,
        items = items.mapIndexed { i, text -> ListDialogItem(text = text, summary = summaries.getOrNull(i)) },
        onItemClick = onPick,
        onDismissRequest = onDismiss,
    )
}

/**
 * The first-connect informed consent: what the VPN connection does, where profiles come from, and
 * the official "don't ask me again" checkbox. [onConfirm] receives the checkbox state.
 */
@Composable
fun FirstConnectDialog(
    onConfirm: (dontRemind: Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlaySecurityDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = stringResource(R.string.coui_first_connect_title),
        summary = stringResource(R.string.coui_first_connect_summary),
        statement = stringResource(R.string.coui_first_connect_statement),
        checkboxText = stringResource(R.string.coui_dont_remind),
        confirmText = stringResource(R.string.connect),
        cancelText = stringResource(android.R.string.cancel),
        onConfirm = onConfirm,
        onCancel = onCancel,
    )
}

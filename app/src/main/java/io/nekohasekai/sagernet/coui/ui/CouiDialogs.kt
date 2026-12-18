package io.nekohasekai.sagernet.coui.ui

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

/**
 * The shared COUI dialog frame: a blurred panel over the page backdrop with [title], optional [summary]
 * and the [content] button bar; [customContent] is an optional body above the buttons.
 */
@Composable
internal fun CouiOverlayDialog(
    title: String,
    onDismissRequest: () -> Unit,
    summary: String? = null,
    show: Boolean = true,
    customContent: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val backgroundModifier = blur?.backgroundModifier ?: Modifier
    val backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor()
    val materialStroke = blur != null
    if (customContent != null) {
        OverlayDialog(
            show = show,
            backgroundModifier = backgroundModifier,
            backgroundColor = backgroundColor,
            materialStroke = materialStroke,
            title = title,
            summary = summary,
            onDismissRequest = onDismissRequest,
            customContent = customContent,
        ) { content() }
    } else {
        OverlayDialog(
            show = show,
            backgroundModifier = backgroundModifier,
            backgroundColor = backgroundColor,
            materialStroke = materialStroke,
            title = title,
            summary = summary,
            onDismissRequest = onDismissRequest,
        ) { content() }
    }
}

/** A message dialog with cancel / confirm capsule buttons, blurred with the page backdrop. No cancel button when [cancelText] is null. */
@Composable
fun CouiConfirmDialog(
    show: Boolean,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    summary: String? = null,
    cancelText: String? = null,
    destructive: Boolean = false,
) {
    CouiOverlayDialog(
        title = title,
        summary = summary,
        show = show,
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
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    summaries: List<String?> = emptyList(),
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
 * The unsaved-changes prompt shared by the editors: save (positive, primary), discard (neutral, drawn in the
 * error colour as the destructive action) or keep editing (negative). Tapping outside cancels too.
 */
@Composable
fun UnsavedChangesDialog(
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    CouiOverlayDialog(
        title = stringResource(R.string.unsaved_changes_prompt),
        onDismissRequest = onCancel,
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = stringResource(android.R.string.cancel), onClick = onCancel),
            neutral = DialogButtonBarAction(text = stringResource(R.string.discard), onClick = onDiscard),
            positive = DialogButtonBarAction(
                text = stringResource(R.string.save),
                recommended = true,
                onClick = onSave,
            ),
        )
    }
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

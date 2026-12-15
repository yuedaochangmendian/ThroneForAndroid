package io.nekohasekai.sagernet.coui.kit

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.Dialog
import io.nekohasekai.sagernet.R

/**
 * The host dialog shell: COUI [Dialog] with the effective window backdrop/material for the current
 * appearance switch. Callers keep it composed and flip [visible] (never wrap in `if (visible)`).
 */
@Composable
fun KitDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    confirmAction: CouiDialogAction,
    title: String? = null,
    message: String? = null,
    dismissAction: CouiDialogAction? = null,
    neutralAction: CouiDialogAction? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val (material, backdrop) = rememberKitDialogMaterial()
    Dialog(
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = title,
        message = message,
        confirmAction = confirmAction,
        dismissAction = dismissAction,
        neutralAction = neutralAction,
        material = material,
        backdrop = backdrop,
        content = content,
    )
}

/** A secondary dialog action. */
fun kitAction(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
): CouiDialogAction = CouiDialogAction(
    text = text,
    onClick = onClick,
    enabled = enabled,
    style = if (primary) CouiDialogActionStyle.Primary else CouiDialogActionStyle.Secondary,
)

/** A destructive primary dialog action (delete/remove). */
@Composable
fun kitDestructiveAction(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
): CouiDialogAction = CouiDialogAction(
    text = text,
    onClick = onClick,
    enabled = enabled,
    style = CouiDialogActionStyle.Primary,
    colors = CouiDialogDefaults.primaryActionColors(KitColors.destructive()),
)

/** The shared message box with one acknowledgement button. */
@Composable
fun KitMessageDialog(
    visible: Boolean,
    title: String,
    message: String?,
    confirmText: String,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit = onDismissRequest,
) {
    KitDialog(
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = title,
        message = message,
        confirmAction = kitAction(text = confirmText, primary = true, onClick = onConfirm),
    )
}

/** The shared save / discard / cancel prompt for screens with unsaved edits. */
@Composable
fun KitUnsavedChangesDialog(
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    KitDialog(
        visible = true,
        onDismissRequest = onCancel,
        title = stringResource(R.string.unsaved_changes_prompt),
        confirmAction = kitAction(stringResource(R.string.save), onSave, primary = true),
        dismissAction = kitAction(stringResource(android.R.string.cancel), onCancel),
        neutralAction = kitAction(stringResource(R.string.discard), onDiscard),
    )
}

/** A dialog whose body is plain text; used for the unsaved-changes/delete/confirm prompts. */
@Composable
fun KitConfirmDialog(
    visible: Boolean,
    title: String,
    message: String?,
    confirmText: String,
    cancelText: String?,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    destructive: Boolean = false,
) {
    KitDialog(
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = title,
        message = message,
        confirmAction = if (destructive) kitDestructiveAction(confirmText, onConfirm) else kitAction(confirmText, onConfirm, primary = true),
        dismissAction = cancelText?.let { kitAction(it, onDismissRequest) },
    )
}

package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.CheckboxPreference
import io.nekohasekai.sagernet.coui.kit.KitConfirmDialog
import io.nekohasekai.sagernet.coui.kit.KitDialog
import io.nekohasekai.sagernet.coui.kit.kitAction

/** A message dialog with cancel / confirm capsule buttons. No cancel button when [cancelText] is null. */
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
    KitConfirmDialog(
        visible = show,
        title = title,
        message = summary,
        confirmText = confirmText,
        cancelText = cancelText,
        onConfirm = onConfirm,
        onDismissRequest = onDismiss,
        destructive = destructive,
    )
}

/** A single-choice list dialog (menus, pickers). */
@Composable
fun CouiChoiceDialog(
    show: Boolean,
    title: String,
    items: List<String>,
    summaries: List<String?> = emptyList(),
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = CouiPageDefaults.themeColors()
    val cancel = stringResource(android.R.string.cancel)
    KitDialog(
        visible = show,
        onDismissRequest = onDismiss,
        title = title,
        confirmAction = kitAction(cancel, onDismiss),
    ) {
        items.forEachIndexed { index, text ->
            val summary = summaries.getOrNull(index)
            Item(
                onClick = { onPick(index); onDismiss() },
                title = { Text(text = text, kind = CouiTextKind.ItemTitle, color = colors.title) },
                summary = if (!summary.isNullOrEmpty()) {
                    { Text(text = summary, kind = CouiTextKind.ItemSummary, color = colors.summary) }
                } else {
                    null
                },
            )
            if (index != items.lastIndex) Divider()
        }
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
    var dontRemind by remember { mutableStateOf(false) }
    val colors = CouiPageDefaults.themeColors()
    KitDialog(
        visible = true,
        onDismissRequest = onCancel,
        title = stringResource(R.string.coui_first_connect_title),
        message = stringResource(R.string.coui_first_connect_summary),
        confirmAction = kitAction(stringResource(R.string.connect), { onConfirm(dontRemind) }, primary = true),
        dismissAction = kitAction(stringResource(android.R.string.cancel), onCancel),
    ) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(
                text = stringResource(R.string.coui_first_connect_statement),
                kind = CouiTextKind.ItemSummary,
                color = colors.summary,
            )
            CheckboxPreference(
                title = stringResource(R.string.coui_dont_remind),
                checked = dontRemind,
                onCheckedChange = { dontRemind = it },
            )
        }
    }
}

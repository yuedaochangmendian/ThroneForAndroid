package io.nekohasekai.sagernet.coui.kit

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonColors
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.checkbox.Checkbox
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icon.Icon
import com.itos.coui.input.CouiHapticFeedback
import com.itos.coui.input.performCouiHapticFeedback
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.radiobutton.RadioButton
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.TextField
import com.itos.coui.theme.CouiTheme
import io.nekohasekai.sagernet.R
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------------------
// Layout primitives
// ---------------------------------------------------------------------------------------------------------

/** A page card: the COUI page card color and shape, optionally clickable with the COUI list feedback. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CouiPageDefaults.themeColors()
    val shape = CouiPageDefaults.shape
    val base = modifier.clip(shape).background(colors.card)
    if (onClick != null) {
        val source = remember { MutableInteractionSource() }
        Box(
            base.couiButtonFeedback(CouiTheme.isDark, source, list = true)
                .clickable(source, null, role = Role.Button, onClick = onClick)
        ) { Column(content = content) }
    } else {
        Box(base) { Column(content = content) }
    }
}

/** The `item(key = ...) { ... }` builder of [CardListGroup]. */
class KitCardListScope {
    internal val items = ArrayList<Pair<Any?, @Composable () -> Unit>>()

    fun item(key: Any? = null, content: @Composable () -> Unit) {
        items.add(key to content)
    }

    fun items(count: Int, key: ((Int) -> Any?)? = null, itemContent: @Composable (Int) -> Unit) {
        for (i in 0 until count) item(key?.invoke(i)) { itemContent(i) }
    }

    fun <T> items(list: List<T>, key: ((T) -> Any?)? = null, itemContent: @Composable (T) -> Unit) {
        for (v in list) item(key?.invoke(v)) { itemContent(v) }
    }
}

/** A card body whose entries are separated by COUI dividers, matching the previous CardListGroup DSL. */
@Composable
fun CardListGroup(modifier: Modifier = Modifier, content: KitCardListScope.() -> Unit) {
    val scope = KitCardListScope().apply(content)
    Column(modifier) {
        scope.items.forEachIndexed { index, entry ->
            if (index > 0) Divider()
            entry.second()
        }
    }
}

/** Card section heading using the COUI group title typography and margins. */
@Composable
fun PreferenceCategory(title: String) {
    val colors = CouiPageDefaults.themeColors()
    Text(
        text = title,
        kind = CouiTextKind.GroupTitle,
        color = colors.summary,
        textAlign = TextAlign.Start,
        modifier = Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 12.dp, bottom = 8.dp),
    )
}

/** One title/summary row of the COUI [Item] layout. */
@Composable
private fun KitRow(
    title: String?,
    summary: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    feedbackModifier: Modifier = Modifier,
    titleSuffix: (@Composable () -> Unit)? = null,
) {
    if (title == null && summary == null) return
    val colors = CouiPageDefaults.themeColors()
    Item(
        modifier = modifier.then(feedbackModifier),
        icon = leading,
        enabled = enabled,
        onClick = onClick,
        title = {
            if (title != null) {
                if (titleSuffix == null) {
                    Text(
                        text = title,
                        kind = CouiTextKind.ItemTitle,
                        color = if (enabled) colors.title else colors.disabled,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            kind = CouiTextKind.ItemTitle,
                            color = if (enabled) colors.title else colors.disabled,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        titleSuffix()
                    }
                }
            }
        },
        summary = if (!summary.isNullOrEmpty()) {
            {
                Text(
                    text = summary,
                    kind = CouiTextKind.ItemSummary,
                    color = if (enabled) colors.summary else colors.disabled,
                )
            }
        } else {
            null
        },
        trailing = trailing,
    )
}

// ---------------------------------------------------------------------------------------------------------
// Preference-style rows (rebuilt on COUI Item / controls)
// ---------------------------------------------------------------------------------------------------------

@Composable
fun BasicComponent(
    title: String? = null,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
    showChevron: Boolean = true,
) {
    val colors = CouiPageDefaults.themeColors()
    // Every clickable row gets an affordance: a row-specific action glyph when given, otherwise the
    // standard trailing chevron (so plain value rows and navigable rows are distinguishable at a glance).
    val trailing: @Composable () -> Unit = {
        val icon = when {
            trailingIcon != null -> trailingIcon
            enabled && onClick != null && showChevron -> KitIcons.ChevronRight
            else -> null
        }
        if (icon != null) {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) colors.summary else colors.disabled,
            )
        }
    }
    KitRow(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) onClick else null,
        trailing = trailing,
    )
}

@Composable
fun ArrowPreference(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    arrow: ImageVector = KitIcons.ChevronRight,
    trailingContent: (@Composable () -> Unit)? = null,
    titleSuffix: (@Composable () -> Unit)? = null,
) {
    val colors = CouiPageDefaults.themeColors()
    KitRow(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) onClick else null,
        titleSuffix = titleSuffix,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (trailingContent != null) {
                    trailingContent()
                    Spacer(Modifier.width(4.dp))
                }
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = arrow,
                    contentDescription = null,
                    tint = if (enabled) colors.summary else colors.disabled,
                )
            }
        },
    )
}

@Composable
fun SwitchPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String? = null,
    summary: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = CouiPageDefaults.themeColors()
    val source = remember { MutableInteractionSource() }
    val view = LocalView.current
    val interactive = modifier.couiButtonFeedback(CouiTheme.isDark, source, enabled, list = true)
        .toggleable(checked, source, null, enabled, Role.Switch) { target ->
            view.performCouiHapticFeedback(CouiHapticFeedback.Switch); onCheckedChange(target)
        }
    Item(
        modifier = interactive,
        enabled = enabled,
        onClick = null,
        title = {
            if (title != null) Text(
                text = title,
                kind = CouiTextKind.ItemTitle,
                color = if (enabled) colors.title else colors.disabled,
            )
        },
        summary = if (!summary.isNullOrEmpty()) {
            { Text(text = summary, kind = CouiTextKind.ItemSummary, color = if (enabled) colors.summary else colors.disabled) }
        } else {
            null
        },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                onDragCheckedChange = onCheckedChange,
                enabled = enabled,
                interactionSource = source,
            )
        },
    )
}

@Composable
fun SwitchWithDividerPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String? = null,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = CouiPageDefaults.themeColors()
    val source = remember { MutableInteractionSource() }
    KitRow(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) onClick else null,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                interactionSource = source,
            )
            if (onClick != null) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = KitIcons.ChevronRight,
                    contentDescription = null,
                    tint = if (enabled) colors.summary else colors.disabled,
                )
            }
        },
    )
}

@Composable
fun CheckboxPreference(
    title: String? = null,
    summary: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = CouiPageDefaults.themeColors()
    val source = remember { MutableInteractionSource() }
    Item(
        modifier = modifier.couiButtonFeedback(CouiTheme.isDark, source, enabled, list = true)
            .toggleable(checked, source, null, enabled, Role.Checkbox, onCheckedChange),
        enabled = enabled,
        onClick = null,
        title = {
            if (title != null) Text(
                text = title,
                kind = CouiTextKind.ItemTitle,
                color = if (enabled) colors.title else colors.disabled,
            )
        },
        summary = if (!summary.isNullOrEmpty()) {
            { Text(text = summary, kind = CouiTextKind.ItemSummary, color = if (enabled) colors.summary else colors.disabled) }
        } else {
            null
        },
        trailing = { Checkbox(checked = checked, enabled = enabled) },
    )
}

@Composable
fun RadioButtonPreference(
    title: String? = null,
    titleText: String? = null,
    summary: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    startAction: (@Composable () -> Unit)? = null,
    startActionWidth: Dp = 92.dp,
    titleSuffix: (@Composable () -> Unit)? = null,
    endActions: @Composable RowScope.() -> Unit = {},
) {
    val displayTitle = title ?: titleText
    val colors = CouiPageDefaults.themeColors()
    val source = remember { MutableInteractionSource() }
    val row = modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = CouiPageDefaults.rowMinHeight)
        .couiButtonFeedback(CouiTheme.isDark, source, enabled, list = true)
        .selectable(selected, source, null, enabled, Role.RadioButton, onClick)
        .padding(horizontal = 10.dp, vertical = 9.dp)
    Row(row, verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, enabled = enabled)
        if (startAction != null) {
            Spacer(Modifier.width(6.dp))
            Box(Modifier.width(startActionWidth), contentAlignment = Alignment.CenterStart) { startAction() }
        }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CouiPageDefaults.summarySpacing)) {
            if (displayTitle != null) {
                if (titleSuffix == null) {
                    Text(
                        text = displayTitle,
                        kind = CouiTextKind.ItemTitle,
                        color = if (enabled) colors.title else colors.disabled,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = displayTitle,
                            kind = CouiTextKind.ItemTitle,
                            color = if (enabled) colors.title else colors.disabled,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        titleSuffix()
                    }
                }
            }
            if (!summary.isNullOrEmpty()) {
                Text(
                    text = summary,
                    kind = CouiTextKind.ItemSummary,
                    color = if (enabled) colors.summary else colors.disabled,
                )
            }
        }
        endActions()
    }
}

@Composable
fun SlideSelectPreference(
    title: String,
    selectionText: String?,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KitRow(
        title = title,
        summary = selectionText ?: summary,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) onClick else null,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!summary.isNullOrEmpty() && !selectionText.isNullOrEmpty()) {
                    Text(
                        text = summary,
                        kind = CouiTextKind.ItemSummary,
                        color = CouiPageDefaults.themeColors().summary,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = KitIcons.Selector,
                    contentDescription = null,
                    tint = CouiPageDefaults.themeColors().summary,
                )
            }
        },
    )
}

@Composable
fun InputPreference(
    value: String,
    onValueChange: (String) -> Unit,
    title: String? = null,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    hint: String? = null,
    showPasswordToggle: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    var revealed by remember { mutableStateOf(false) }
    val transformation = when {
        !showPasswordToggle -> visualTransformation
        revealed -> VisualTransformation.None
        else -> visualTransformation
    }
    TextField(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        value = value,
        onValueChange = onValueChange,
        minLines = 1,
        maxLines = 1,
        keyboardOptions = keyboardOptions,
        visualTransformation = transformation,
        title = title,
        placeholder = hint,
        trailing = if (showPasswordToggle) {
            {
                val source = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .clickable(source, null, role = Role.Button) { revealed = !revealed },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = if (revealed) KitIcons.EyeOff else KitIcons.Eye,
                        contentDescription = stringResource(
                            if (revealed) R.string.coui_hide_password else R.string.coui_show_password,
                        ),
                        tint = CouiPageDefaults.themeColors().summary,
                    )
                }
            }
        } else {
            null
        },
    )
}

data class ListPreferenceEntry(val text: String, val enabled: Boolean = true)

@Composable
fun MultiSelectListPreference(
    entries: List<ListPreferenceEntry>,
    selectedIndices: Set<Int>,
    onSelectedIndicesChange: (Set<Int>) -> Unit,
    title: String,
    summary: String? = null,
    confirmButtonText: String,
    cancelButtonText: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    maxSelections: Int? = null,
) {
    var open by remember { mutableStateOf(false) }
    var draft by remember(open) { mutableStateOf(selectedIndices) }
    val colors = CouiPageDefaults.themeColors()
    KitRow(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) ({ draft = selectedIndices; open = true }) else null,
        trailing = {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = KitIcons.ChevronRight,
                contentDescription = null,
                tint = if (enabled) colors.summary else colors.disabled,
            )
        },
    )
    val (material, backdrop) = rememberKitDialogMaterial()
    Dialog(
        visible = open,
        onDismissRequest = { open = false },
        title = title,
        confirmAction = CouiDialogAction(
            text = confirmButtonText,
            style = CouiDialogActionStyle.Primary,
            onClick = { onSelectedIndicesChange(draft); open = false },
        ),
        dismissAction = CouiDialogAction(text = cancelButtonText, onClick = { open = false }),
        material = material,
        backdrop = backdrop,
    ) {
        entries.forEachIndexed { index, entry ->
            val checked = index in draft
            // The selection cap is evaluated against the live draft so unchecking an item in the
            // dialog immediately re-enables the other choices.
            val itemEnabled = entry.enabled && (checked || maxSelections == null || draft.size < maxSelections)
            val source = remember(entry, checked) { MutableInteractionSource() }
            Item(
                modifier = Modifier.couiButtonFeedback(CouiTheme.isDark, source, itemEnabled, list = true)
                    .toggleable(checked, source, null, itemEnabled, Role.Checkbox) { on ->
                        draft = if (on) draft + index else draft - index
                    },
                enabled = itemEnabled,
                onClick = null,
                title = {
                    Text(
                        text = entry.text,
                        kind = CouiTextKind.ItemTitle,
                        color = if (itemEnabled) colors.title else colors.disabled,
                    )
                },
                trailing = { Checkbox(checked = checked, enabled = itemEnabled) },
            )
            if (index != entries.lastIndex) Divider()
        }
    }
}

@Composable
fun ActivityDialogPreference(
    entries: List<ListPreferenceEntry>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    title: String,
    dialogTitle: String = title,
    summary: String? = null,
    showValue: Boolean = true,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val colors = CouiPageDefaults.themeColors()
    KitRow(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) ({ open = true }) else null,
        trailing = {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = KitIcons.ChevronRight,
                contentDescription = null,
                tint = if (enabled) colors.summary else colors.disabled,
            )
        },
    )
    val (material, backdrop) = rememberKitDialogMaterial()
    if (entries.isNotEmpty()) {
        SingleChoiceDialog(
            visible = open,
            title = dialogTitle,
            items = entries.mapIndexed { index, entry ->
                CouiSingleChoiceItem(value = index, text = entry.text, enabled = entry.enabled)
            },
            selectedValue = selectedIndex.takeIf { it in entries.indices },
            onItemSelected = { index -> open = false; onSelectedIndexChange(index) },
            onDismissRequest = { open = false },
            material = material,
            backdrop = backdrop,
        )
    }
}

enum class InstallLoadState { Idle, Loading, Paused, Failed }

@Composable
fun LoadInstallProgressPreference(
    title: String,
    progressText: String,
    summary: String? = null,
    state: InstallLoadState = InstallLoadState.Idle,
    enabled: Boolean = true,
    onProgressClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    titleSuffix: (@Composable () -> Unit)? = null,
) {
    val colors = CouiPageDefaults.themeColors()
    KitRow(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) onClick else null,
        titleSuffix = titleSuffix,
        trailing = {
            val source = remember { MutableInteractionSource() }
            val destructive = state == InstallLoadState.Failed
            Box(
                Modifier
                    .defaultMinSize(minHeight = 32.dp)
                    .clip(CouiPageDefaults.shape)
                    .background(
                        if (destructive) KitColors.destructive().copy(alpha = 0.14f) else colors.accent.copy(alpha = 0.12f),
                    )
                    .couiButtonFeedback(CouiTheme.isDark, source, enabled && onProgressClick != null)
                    .clickable(source, null, enabled && onProgressClick != null, role = Role.Button) {
                        onProgressClick?.invoke()
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = progressText,
                    kind = CouiTextKind.ItemValue,
                    color = when {
                        !enabled -> colors.disabled
                        destructive -> KitColors.destructive()
                        else -> colors.accent
                    },
                )
            }
        },
    )
}

@Composable
fun AppInfoPreference(
    appName: String,
    appVersion: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    contentDescription: String? = null,
    copyText: String? = null,
    onCopyClick: (() -> Unit)? = null,
) {
    val colors = CouiPageDefaults.themeColors()
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp)) {
        if (icon != null) {
            Box(Modifier.size(64.dp).clip(CouiPageDefaults.shape), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.height(12.dp))
        }
        Text(text = appName, kind = CouiTextKind.ItemTitle, color = colors.title)
        Text(text = appVersion, kind = CouiTextKind.ItemSummary, color = colors.summary)
        if (copyText != null && onCopyClick != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onCopyClick, style = CouiButtonStyle.Secondary) {
                Icon(modifier = Modifier.size(20.dp), imageVector = KitIcons.Copy, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(text = copyText, kind = CouiTextKind.Button)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------
// Host buttons / surfaces / text helpers
// ---------------------------------------------------------------------------------------------------------

/**
 * The circular icon button: a 44dp COUI [Button] (transparent by default, primary when a background
 * colour is supplied) so every icon action uses the library's press motion, contour and feedback.
 * Top-app-bar actions that have a COUI toolbar backdrop use [TopAppBarButton] instead.
 */
@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backgroundColor: Color = Color.Unspecified,
    content: @Composable () -> Unit,
) {
    val filled = backgroundColor.isSpecified
    Button(
        onClick = onClick,
        modifier = modifier.size(44.dp),
        enabled = enabled,
        style = if (filled) CouiButtonStyle.Primary else CouiButtonStyle.Transparent,
        colors = if (filled) {
            CouiButtonDefaults.primaryColors(backgroundColor)
        } else {
            CouiButtonDefaults.transparentColors(CouiTheme.isDark)
        },
        contentPadding = PaddingValues(0.dp),
    ) {
        content()
    }
}

/** A COUI pill tag for protocol names; uses the theme accent tint instead of a hard-coded blue. */
@Composable
fun TagView(text: String, modifier: Modifier = Modifier) {
    val accent = CouiTheme.colorScheme.accent
    Box(
        modifier.clip(CouiPageDefaults.shape)
            .background(accent.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            kind = CouiTextKind.GroupTitle,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The COUI text field wrapper for the legacy `label`/`singleLine` call sites. */
@Composable
fun KitTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String? = null,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    showClearButton: Boolean = false,
    autoFocus: Boolean = false,
    textStyle: TextStyle = TextStyle.Default,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
) {
    TextField(
        modifier = modifier,
        value = value,
        onValueChange = onValueChange,
        autoFocus = autoFocus,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = if (fontSize != TextUnit.Unspecified) textStyle.copy(fontSize = fontSize) else textStyle,
        title = label,
        trailing = if (showClearButton && value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = KitIcons.Close,
                        contentDescription = stringResource(R.string.navigation_close),
                        tint = CouiPageDefaults.themeColors().summary,
                    )
                }
            }
        } else {
            null
        },
    )
}

// ---------------------------------------------------------------------------------------------------------
// Small host feedback widgets
// ---------------------------------------------------------------------------------------------------------

@Composable
fun Chip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    val colors = CouiTheme.colorScheme
    // COUI buttons are the pill controls of the design system: selected uses an accent-tinted
    // capsule, unselected the neutral secondary capsule.
    val buttonColors = if (selected) {
        CouiButtonColors(
            surface = colors.accent.copy(alpha = 0.16f),
            content = colors.accent,
            disabledSurface = colors.accent.copy(alpha = 0.08f),
            disabledContent = colors.accent.copy(alpha = 0.38f),
        )
    } else {
        CouiButtonDefaults.secondaryColors(CouiTheme.isDark)
    }
    Button(
        onClick = onClick,
        modifier = modifier,
        style = CouiButtonStyle.Secondary,
        colors = buttonColors,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    ) {
        Text(text = label, kind = CouiTextKind.ItemValue, maxLines = 1)
    }
}

@Composable
fun TopTips(
    text: String,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    startIcon: (@Composable () -> Unit)? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
) {
    if (!visible) return
    val colors = CouiPageDefaults.themeColors()
    Row(
        modifier.fillMaxWidth().clip(CouiPageDefaults.shape).background(colors.card)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (startIcon != null) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { startIcon() }
            Spacer(Modifier.width(10.dp))
        }
        Text(text = text, kind = CouiTextKind.ItemSummary, color = colors.title, modifier = Modifier.weight(1f))
        if (actionText != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            Button(onClick = onAction, style = CouiButtonStyle.Transparent) {
                Text(text = actionText, kind = CouiTextKind.Button, color = colors.accent)
            }
        }
        if (onClose != null) {
            IconButton(onClick = onClose) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = KitIcons.Close,
                    contentDescription = stringResource(R.string.navigation_close),
                    tint = colors.summary,
                )
            }
        }
    }
}

enum class CompleteStateType { Success, Failed }

@Composable
fun CompleteState(
    title: String,
    type: CompleteStateType,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    replayKey: Any? = null,
    animationSize: Dp = 48.dp,
) {
    val colors = CouiPageDefaults.themeColors()
    val ok = type == CompleteStateType.Success
    // The completion glyph replays its entrance whenever the state changes (replayKey), as the
    // original COUI complete-state animation did.
    val scale = remember { Animatable(1f) }
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(replayKey) {
        scale.snapTo(0.6f)
        alpha.snapTo(0f)
        launch { scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) }
        alpha.animateTo(1f, tween(durationMillis = 220))
    }
    Column(
        modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(animationSize)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    this.alpha = alpha.value
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                modifier = Modifier.size(animationSize),
                imageVector = if (ok) KitIcons.Check else KitIcons.Failed,
                contentDescription = null,
                tint = if (ok) colors.accent else KitColors.destructive(),
            )
        }
        Text(text = title, kind = CouiTextKind.ItemTitle, color = colors.title)
        if (!subtitle.isNullOrEmpty()) {
            Text(
                text = subtitle,
                kind = CouiTextKind.ItemSummary,
                color = colors.summary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null,
    icon: ImageVector = KitIcons.Inbox,
) {
    val colors = CouiPageDefaults.themeColors()
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            modifier = Modifier.size(48.dp),
            imageVector = icon,
            contentDescription = null,
            tint = colors.summary,
        )
        Text(text = title, kind = CouiTextKind.ItemTitle, color = colors.title, textAlign = TextAlign.Center)
        if (!subtitle.isNullOrEmpty()) {
            Text(
                text = subtitle,
                kind = CouiTextKind.ItemSummary,
                color = colors.summary,
                textAlign = TextAlign.Center,
            )
        }
        if (actionText != null && onActionClick != null) {
            Button(onClick = onActionClick, style = CouiButtonStyle.Primary) {
                Text(text = actionText, kind = CouiTextKind.Button)
            }
        }
    }
}

@Composable
fun SearchHistory(
    title: String,
    items: List<String>,
    onItemClick: (String) -> Unit,
    onClear: () -> Unit,
    clearContentDescription: String,
    modifier: Modifier = Modifier,
) {
    val colors = CouiPageDefaults.themeColors()
    if (items.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, kind = CouiTextKind.GroupTitle, color = colors.summary, textAlign = TextAlign.Start, modifier = Modifier.weight(1f))
            IconButton(onClick = onClear) {
                Icon(modifier = Modifier.size(20.dp), imageVector = KitIcons.Delete, contentDescription = clearContentDescription, tint = colors.summary)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            CardListGroup {
                items.forEach { item ->
                    item(key = item) {
                        Item(
                            onClick = { onItemClick(item) },
                            title = { Text(text = item, kind = CouiTextKind.ItemTitle, color = colors.title) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = CouiTheme.typography.label,
    color: Color = CouiPageDefaults.themeColors().summary,
) {
    BasicText(
        text = text,
        modifier = modifier.basicMarquee(),
        style = style,
        color = { color },
        maxLines = 1,
    )
}


// ---------------------------------------------------------------------------------------------------------
// Swipe-to-reveal row (COUI only publishes the reveal defaults; this is the host replacement)
// ---------------------------------------------------------------------------------------------------------

data class SwipeAction(val label: String, val color: Color = Color.Unspecified)

class SwipeActionState internal constructor() {
    internal var offset by mutableStateOf(0f)
    internal var revealWidth by mutableStateOf(0f)
    internal var fullSwipe by mutableStateOf(0f)

    suspend fun close() {
        offset = 0f
    }
}

@Composable
fun rememberSwipeActionItemState(): SwipeActionState = remember { SwipeActionState() }

@Composable
fun SwipeActionItem(
    actions: List<SwipeAction>,
    onActionClick: (Int) -> Unit,
    state: SwipeActionState,
    onDelete: (() -> Unit)? = null,
    deleteContentDescription: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = CouiPageDefaults.themeColors()
    val scope = rememberCoroutineScope()
    val actionWidth = 84.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val totalWidth = remember(actions.size, onDelete, density) {
        with(density) { (actionWidth * (actions.size + if (onDelete != null) 1 else 0)).toPx() }
    }
    androidx.compose.runtime.SideEffect { state.revealWidth = totalWidth }
    Box(Modifier.fillMaxWidth()) {
        // Actions behind the content, aligned to the end.
        Row(
            Modifier.matchParentSize(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val btnModifier = Modifier.width(actionWidth).fillMaxHeight()
            actions.forEachIndexed { index, action ->
                val source = remember(action) { MutableInteractionSource() }
                Box(
                    btnModifier
                        .background(if (action.color.isSpecified) action.color else colors.accent)
                        .clickable(source, null, role = Role.Button) {
                            onActionClick(index)
                            scope.launch { state.close() }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = action.label, kind = CouiTextKind.Button, color = Color.White, maxLines = 1)
                }
            }
            if (onDelete != null) {
                val source = remember { MutableInteractionSource() }
                Box(
                    btnModifier
                        .background(KitColors.destructive())
                        .clickable(source, null, role = Role.Button) {
                            scope.launch { state.close() }
                            onDelete()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = KitIcons.Delete,
                        contentDescription = deleteContentDescription,
                        tint = Color.White,
                    )
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(colors.card)
                .offset { androidx.compose.ui.unit.IntOffset(0, 0) }
                .graphicsLayer { translationX = -state.offset }
                .pointerInput(totalWidth) {
                    var start = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { start = state.offset },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            state.offset = (start - dragAmount).coerceIn(0f, totalWidth)
                        },
                        onDragEnd = {
                            scope.launch {
                                if (actions.isEmpty() && onDelete != null && state.offset > totalWidth * 0.55f) {
                                    state.close()
                                    onDelete()
                                } else if (state.offset > totalWidth * 0.35f) {
                                    state.offset = totalWidth
                                } else {
                                    state.close()
                                }
                            }
                        },
                        onDragCancel = { scope.launch { state.close() } },
                    )
                },
        ) { content() }
    }
}

@Composable
fun KitFab(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (ApiGate.isApi34) {
        val renderer = rememberKitStandaloneRenderer()
        if (renderer != null) {
            com.itos.coui.floatingactionbutton.Fab(
                modifier = modifier,
                renderer = renderer,
                onClick = onClick,
            ) { content() }
            return
        }
    }
    Button(
        onClick = onClick,
        modifier = modifier.size(56.dp),
        style = CouiButtonStyle.Primary,
        contentPadding = PaddingValues(0.dp),
    ) { content() }
}

/** Host chip tab row (the COUI-Kit ChipTabRow requires a backdrop source, which page bodies cannot self-sample). */
@Composable
fun ChipTabRow(
    tabs: List<String>,
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tabs.forEachIndexed { index, tab ->
            Chip(selected = index == selectedTabIndex, onClick = { onTabSelected(index) }, label = tab)
        }
    }
}

/** Lazy-list expandable card header + its rows (replaces the suqi8 expandableGroup LazyListScope DSL). */
fun LazyListScope.expandableGroup(
    key: Any,
    title: String,
    summary: String? = null,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    item(key = "expand-$key-header") {
        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = if (expanded) 0.dp else 16.dp)) {
            CardListGroup {
                item(key = "row") {
                    ArrowPreference(
                        title = title,
                        summary = summary,
                        arrow = if (expanded) KitIcons.ChevronDown else KitIcons.ChevronRight,
                        onClick = { onExpandedChange(!expanded) },
                    )
                }
            }
        }
    }
    if (expanded) item(key = "expand-$key-body") { Column { content() } }
}

package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.nekohasekai.sagernet.R

/**
 * The COUI replacement for the legacy "URL detected / How to update?" dialog: the URL and three choices
 * (import into the current group, create a subscription group, import as an HTTP proxy profile).
 */
@Composable
internal fun UrlImportChoiceDialog(
    url: String,
    onAddProfiles: () -> Unit,
    onNewGroup: () -> Unit,
    onHttpProxy: () -> Unit,
    onDismiss: () -> Unit,
) {
    CouiOverlayDialog(
        title = stringResource(R.string.grp_url_detected),
        summary = stringResource(R.string.grp_how_to_update, url),
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 8.dp),
            ) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    CardListGroup {
                        item(key = "add-profiles") {
                            BasicComponent(
                                title = stringResource(R.string.grp_add_profiles_to_group),
                                onClick = onAddProfiles,
                            )
                        }
                        item(key = "new-group") {
                            BasicComponent(
                                title = stringResource(R.string.grp_create_subscription_group),
                                onClick = onNewGroup,
                            )
                        }
                        item(key = "http-proxy") {
                            BasicComponent(
                                title = stringResource(R.string.grp_import_http_proxy),
                                onClick = onHttpProxy,
                            )
                        }
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            ),
            positive = null,
        )
    }
}

/** "Add this subscription?" with the auto-update switch, for wrapped subscription links and throne://addsub. */
@Composable
internal fun AddSubscriptionLinkDialog(
    url: String,
    name: String,
    onConfirm: (autoUpdate: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var autoUpdate by remember { mutableStateOf(true) }
    CouiOverlayDialog(
        title = stringResource(R.string.grp_add_subscription),
        summary = stringResource(R.string.grp_add_subscription_prompt, name, url),
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 8.dp),
            ) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    CardListGroup {
                        item(key = "auto-update") {
                            SwitchPreference(
                                checked = autoUpdate,
                                onCheckedChange = { autoUpdate = it },
                                title = stringResource(R.string.grp_auto_update),
                            )
                        }
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            ),
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok),
                recommended = true,
                onClick = { onConfirm(autoUpdate) },
            ),
        )
    }
}

/** Remote routing-profile import prompt with the auto-update switch. */
@Composable
internal fun RouteRemoteImportDialog(
    summary: String,
    onConfirm: (autoUpdate: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var autoUpdate by remember { mutableStateOf(true) }
    CouiOverlayDialog(
        title = stringResource(R.string.route_remote_add_title),
        summary = summary,
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 8.dp),
            ) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    CardListGroup {
                        item(key = "auto-update") {
                            SwitchPreference(
                                checked = autoUpdate,
                                onCheckedChange = { autoUpdate = it },
                                title = stringResource(R.string.route_remote_auto_update),
                            )
                        }
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            ),
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok),
                recommended = true,
                onClick = { onConfirm(autoUpdate) },
            ),
        )
    }
}

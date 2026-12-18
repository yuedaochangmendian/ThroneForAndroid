package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.test.ServiceCatalog
import io.nekohasekai.sagernet.coui.state.ServiceCatalogCache
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.ui.test.CompoundPlan
import io.nekohasekai.sagernet.ui.test.ServiceCheckSelector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The compound test's plan (the legacy CompoundTestDialog): URL test, remove-unavailable, service check and the
 * chosen services, persisted to COMPOUND_TEST_* settings. The service picker replaces this dialog while open.
 */
@Composable
fun CompoundTestPlanDialog(
    onDismiss: () -> Unit,
    onStart: (CompoundPlan) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = DataStore.configurationStore
    var url by remember { mutableStateOf(SettingsRegistry.COMPOUND_TEST_URL.read(store)) }
    var removeUnavailable by remember {
        mutableStateOf(SettingsRegistry.COMPOUND_TEST_REMOVE_UNAVAILABLE.read(store))
    }
    var services by remember { mutableStateOf(SettingsRegistry.COMPOUND_TEST_SERVICES.read(store)) }
    var chosen by remember { mutableStateOf(SettingsRegistry.COMPOUND_TEST_SERVICE_IDS.read(store)) }
    var catalog by remember { mutableStateOf(ServiceCatalogCache.cached()) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (catalog == null) catalog = ServiceCatalogCache.load()
    }

    fun chosenNames(): List<String> {
        val current = catalog ?: return chosen
        return current.checks.filter { it.id in chosen }.distinctBy { it.id }.map { it.name }
    }

    val names = chosenNames()
    val anyStep = url || services
    val valid = anyStep && (!services || names.isNotEmpty())

    if (picking && catalog != null) {
        ServiceCatalogPickerDialog(
            catalog = catalog!!,
            selected = chosen,
            onConfirm = {
                chosen = it
                picking = false
            },
            onDismiss = { picking = false },
        )
        return
    }

    CouiOverlayDialog(
        title = stringResource(R.string.compound_test),
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = stringResource(R.string.compound_test_intro),
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val problem = catalogError
                if (problem != null) {
                    Text(
                        text = problem,
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.red,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                CheckboxPreference(
                    title = stringResource(R.string.test_panel_kind_url),
                    checked = url,
                    onCheckedChange = { url = it },
                )
                CheckboxPreference(
                    title = stringResource(R.string.compound_test_remove_unavailable),
                    summary = stringResource(R.string.compound_test_remove_unavailable_tip),
                    checked = removeUnavailable && url,
                    onCheckedChange = { if (url) removeUnavailable = it },
                )
                CheckboxPreference(
                    title = stringResource(R.string.service_check),
                    summary = stringResource(R.string.compound_test_services_tip),
                    checked = services,
                    onCheckedChange = { services = it },
                )
                BasicComponent(
                    title = if (names.isEmpty()) {
                        stringResource(R.string.compound_test_choose_services)
                    } else {
                        names.joinToString(", ")
                    },
                    summary = stringResource(R.string.service_check_services),
                    enabled = services,
                    onClick = {
                        if (!services) return@BasicComponent
                        val current = catalog
                        if (current != null) {
                            picking = true
                        } else {
                            scope.launch {
                                val loaded = ServiceCatalogCache.load(force = true)
                                    ?: withContext(Dispatchers.IO) { ServiceCheckSelector.described() }
                                if (loaded == null || loaded.checks.isEmpty()) {
                                    catalogError = context.getString(R.string.service_check_services_unknown)
                                } else {
                                    catalogError = null
                                    catalog = loaded
                                    picking = true
                                }
                            }
                        }
                    },
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = stringResource(android.R.string.cancel), onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = stringResource(R.string.profiles_test_start),
                recommended = true,
                enabled = valid,
                onClick = {
                    SettingsRegistry.COMPOUND_TEST_URL.write(store, url)
                    SettingsRegistry.COMPOUND_TEST_REMOVE_UNAVAILABLE.write(store, removeUnavailable)
                    SettingsRegistry.COMPOUND_TEST_SERVICES.write(store, services)
                    SettingsRegistry.COMPOUND_TEST_SERVICE_IDS.write(store, chosen)
                    onStart(
                        CompoundPlan(
                            url = url,
                            removeUnavailable = url && removeUnavailable,
                            services = services,
                            serviceIds = chosen,
                        ),
                    )
                    onDismiss()
                },
            ),
        )
    }
}

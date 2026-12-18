package io.nekohasekai.sagernet.coui.page

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.CoreServiceClient
import io.nekohasekai.sagernet.bg.RouteTester
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.outbound.config.RouteRuleOrigin
import io.nekohasekai.sagernet.outbound.config.RouteRuleOriginKind
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.json.jsonObjectOf
import io.nekohasekai.sagernet.outbound.link.Hosts
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.ui.PackageNameInput
import io.nekohasekai.sagernet.ui.route.RouteJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TARGET_RUNNING = -1L
private const val TARGET_DRAFT = -2L
private const val PROTOCOL_AUTO = "auto"
private const val PROTOCOL_NONE = "none"
private val SNIFFERS = listOf(
    "tls" to "TLS", "http" to "HTTP", "quic" to "QUIC", "dns" to "DNS", "stun" to "STUN",
    "bittorrent" to "BitTorrent", "dtls" to "DTLS", "ssh" to "SSH", "rdp" to "RDP", "ntp" to "NTP",
)

private class RouteTarget(val id: Long, val label: String)

private class RuleNames(
    val origins: List<RouteRuleOrigin>,
    val outbounds: Map<String, String>,
    val builtWith: String,
)

private class ResultStep(
    val rule: String,
    val action: String,
    val details: String,
    val raw: String,
    val deciding: Boolean,
)

private class RouteTestOutcome(
    val message: String? = null,
    val headline: String = "",
    val summary: List<String> = emptyList(),
    val skipped: String? = null,
    val steps: List<ResultStep> = emptyList(),
)

/**
 * The route path lookup (the legacy RouteTesterActivity) as a COUI page: tests the running config, an unsaved
 * route draft ([useDraft] reads [RouteDrafts]) or a routing profile via ICoreService.testRoute, showing the
 * matched rules through the generator's RouteRuleOrigin names and outbound labels. Supports app / domain / IP,
 * port, TCP/UDP and sniffed protocol; the app field opens the COUI [AppPickerPage].
 */
@Composable
fun RouteTesterPage(
    routeId: Long,
    useDraft: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serviceState = rememberServiceState()
    val dataVersion = rememberDataVersion()
    var routes by remember { mutableStateOf<List<RouteProfile>>(emptyList()) }
    var routesLoaded by remember { mutableStateOf(false) }
    var runningRouteId by remember { mutableLongStateOf(0L) }
    var currentRouteId by remember { mutableLongStateOf(0L) }
    var draftName by remember { mutableStateOf<String?>(null) }
    var draftJson by remember { mutableStateOf<String?>(null) }
    var targetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickingApp by rememberSaveable { mutableStateOf(false) }
    var app by rememberSaveable { mutableStateOf("") }
    var domain by rememberSaveable { mutableStateOf("") }
    var ip by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("443") }
    var network by rememberSaveable { mutableStateOf("tcp") }
    var protocol by rememberSaveable { mutableStateOf(PROTOCOL_AUTO) }
    var inbound by rememberSaveable { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<RouteTestOutcome?>(null) }
    var pendingRetest by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(dataVersion) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val list = RouteManager.usable()
                val running = RouteManager.runningRouteId()
                val current = DataStore.currentRouteId
                Triple(list, running, current)
            }.getOrNull()
        }
        if (loaded != null) {
            routes = loaded.first
            runningRouteId = loaded.second
            currentRouteId = loaded.third
        }
        routesLoaded = true
    }
    LaunchedEffect(useDraft, routeId) {
        if (useDraft) {
            val profile = RouteDrafts.get(routeId)?.profile?.copy()
            if (profile != null) {
                draftJson = withContext(Dispatchers.IO) {
                    runCatching { RouteJson.profileToJson(profile) }.getOrNull()
                }
                draftName = profile.name.ifBlank { "#${profile.id}" }
            }
        }
    }

    val targets = buildList {
        if (serviceState == BaseService.State.Connected) {
            add(RouteTarget(TARGET_RUNNING, context.getString(R.string.route_tester_target_running)))
        }
        draftName?.let { name ->
            add(RouteTarget(TARGET_DRAFT, context.getString(R.string.route_tester_draft, name)))
        }
        for (route in routes) {
            add(RouteTarget(route.id, route.name.ifBlank { "#${route.id}" }))
        }
    }
    LaunchedEffect(routes, draftJson, serviceState, currentRouteId) {
        val ids = targets.map { it.id }
        if (targetId == null || ids.none { it == targetId }) {
            targetId = when {
                draftJson != null && useDraft -> TARGET_DRAFT
                routeId > 0 && routeId in ids -> routeId
                serviceState == BaseService.State.Connected -> TARGET_RUNNING
                currentRouteId in ids -> currentRouteId
                else -> ids.firstOrNull()
            }
        }
    }

    LaunchedEffect(serviceState) {
        runningRouteId = withContext(Dispatchers.IO) {
            runCatching { RouteManager.runningRouteId() }.getOrDefault(0L)
        }
    }

    val protocolValues = listOf(PROTOCOL_AUTO, PROTOCOL_NONE) + SNIFFERS.map { it.first }
    val protocolLabels = listOf(
        context.getString(R.string.route_tester_protocol_auto),
        context.getString(R.string.route_tester_protocol_none),
    ) + SNIFFERS.map { it.second }
    val selectedTargetLabel = targets.firstOrNull { it.id == targetId }?.label.orEmpty()
    val targetHint = if (targetId == TARGET_RUNNING) {
        val name = routes.firstOrNull { it.id == runningRouteId }?.name?.takeIf { it.isNotBlank() }
        when {
            name != null -> context.getString(R.string.route_tester_running, name)
            runningRouteId == 0L -> context.getString(R.string.route_tester_running_custom)
            else -> context.getString(R.string.route_tester_running_plain)
        }
    } else {
        context.getString(R.string.route_tester_offline_hint)
    }

    fun buildRequest(): JsonObject? {
        errorText = null
        val appText = app.trim()
        var domainText = domain.trim()
        if (domainText.contains("://")) domainText = Uri.parse(domainText).host.orEmpty()
        domainText = domainText.trimEnd('.')
        var ipText = ip.trim()
        if (ipText.startsWith("[") && ipText.endsWith("]")) ipText = ipText.substring(1, ipText.length - 1)
        if (appText.isEmpty() && domainText.isEmpty() && ipText.isEmpty()) {
            errorText = context.getString(R.string.route_tester_need_input)
            return null
        }
        if (appText.isNotEmpty() && !PackageNameInput.isPackageName(appText)) {
            errorText = context.getString(R.string.picker_invalid_package, appText)
            return null
        }
        if (domainText.isNotEmpty()) {
            if (Hosts.isIpAddress(domainText)) {
                errorText = context.getString(R.string.route_tester_domain_is_ip, domainText)
                return null
            }
            val ace = Hosts.toAce(domainText)
            if (ace.isEmpty()) {
                errorText = context.getString(R.string.route_tester_bad_domain, domainText)
                return null
            }
            domainText = ace
        }
        if (ipText.isNotEmpty() && !Hosts.isIpAddress(ipText)) {
            errorText = context.getString(R.string.route_tester_bad_ip, ipText)
            return null
        }
        val portValue = port.trim().toIntOrNull()
        if (portValue == null || portValue !in 1..65535) {
            errorText = context.getString(R.string.validation_port)
            return null
        }
        return jsonObjectOf(
            "package_name" to appText,
            "domain" to domainText,
            "ip" to ipText,
            "port" to portValue,
            "network" to network,
            "protocol" to protocol,
            "inbound" to inbound.trim(),
        )
    }

    fun runTest() {
        if (busy) return
        val request = buildRequest() ?: return
        val target = targetId
        if (target == null) {
            errorText = context.getString(R.string.route_tester_select_route)
            return
        }
        if (target == TARGET_RUNNING) {
            request["running"] = true
        } else if (target == TARGET_DRAFT) {
            val json = draftJson
            if (json == null) {
                errorText = context.getString(R.string.route_tester_route_gone)
                return
            }
            request["route_json"] = json
        } else {
            request["route_id"] = target
        }
        busy = true
        outcome = null
        errorText = null
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    CoreServiceClient.call { it.testRoute(request.toCompact()) }
                } catch (e: Exception) {
                    jsonObjectOf("error" to e.readableMessage).toCompact()
                }
            }
            busy = false
            val reply = JsonInput.parseObject(text)
            if (target == TARGET_RUNNING && reply.bool("not_running")) {
                val fallback = DataStore.runningRouteId.takeIf { it > 0L } ?: DataStore.currentRouteId
                if (fallback > 0L) {
                    targetId = fallback
                    pendingRetest = true
                } else {
                    outcome = RouteTestOutcome(message = context.getString(R.string.route_tester_route_gone))
                }
            } else {
                outcome = parseReply(context, reply)
            }
        }
    }

    LaunchedEffect(pendingRetest, targetId, routes) {
        if (pendingRetest && targetId != null) {
            pendingRetest = false
            runTest()
        }
    }

    if (pickingApp) {
        BackHandler(enabled = pickingApp) { pickingApp = false }
        val selected = app.trim().takeIf { PackageNameInput.isPackageName(it) }
        AppPickerPage(
            selected = if (selected != null) listOf(selected) else emptyList(),
            onBack = { pickingApp = false },
            onDone = { values ->
                app = values.lastOrNull().orEmpty()
                pickingApp = false
            },
            modifier = modifier,
        )
        return
    }

    CouiPage(
        title = stringResource(R.string.route_tester),
        modifier = modifier,
        subtitle = selectedTargetLabel,
        onBack = onBack,
        wide = isWideWindow(),
        actions = {
            CouiCircleAction(
                icon = COUIIcons.Play,
                contentDescription = stringResource(R.string.route_tester_test),
                enabled = routesLoaded && !busy && targetId != null,
                container = true,
                onClick = { runTest() },
            )
        },
    ) {
        item(key = "form") {
            val colors = COUITheme.colorScheme
            val targetLabels = targets.map { it.label }
            val targetIndex = targets.indexOfFirst { it.id == targetId }.takeIf { it >= 0 } ?: 0
            val protocolIndex = protocolValues.indexOf(protocol).takeIf { it >= 0 } ?: 0
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                // Explicit zero row inset: the preference rows keep their own 16dp inside margin; only
                // the plain fields and captions get horizontal padding here.
                Column(Modifier.fillMaxWidth()) {
                    OverlayDropdownPreference(
                        title = stringResource(R.string.route_tester_target),
                        items = targetLabels.ifEmpty { listOf("—") },
                        selectedIndex = targetIndex,
                        onSelectedIndexChange = { index ->
                            targets.getOrNull(index)?.let { targetId = it.id }
                        },
                    )
                    Text(
                        text = targetHint,
                        style = COUITheme.textStyles.caption,
                        color = colors.labelSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    )
                    RouteTesterField(
                        value = app,
                        onValueChange = { app = it },
                        label = stringResource(R.string.route_tester_app),
                    )
                    BasicComponent(
                        title = stringResource(R.string.route_tester_pick_app),
                        summary = app.trim().takeIf { it.isNotEmpty() },
                        onClick = { pickingApp = true },
                    )
                    RouteTesterField(
                        value = domain,
                        onValueChange = { domain = it },
                        label = stringResource(R.string.route_rule_domain),
                    )
                    RouteTesterField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = stringResource(R.string.route_tester_ip),
                    )
                    RouteTesterField(
                        value = port,
                        onValueChange = { port = it },
                        label = stringResource(R.string.route_rule_port),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.route_rule_network),
                        style = COUITheme.textStyles.bodyS,
                        color = colors.labelPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp).padding(vertical = 4.dp),
                    )
                    ChipTabRow(
                        tabs = listOf("TCP", "UDP"),
                        selectedTabIndex = if (network == "udp") 1 else 0,
                        onTabSelected = { network = if (it == 1) "udp" else "tcp" },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    OverlayDropdownPreference(
                        title = stringResource(R.string.route_tester_protocol),
                        items = protocolLabels,
                        selectedIndex = protocolIndex,
                        onSelectedIndexChange = { index ->
                            protocolValues.getOrNull(index)?.let { protocol = it }
                        },
                    )
                    RouteTesterField(
                        value = inbound,
                        onValueChange = { inbound = it },
                        label = stringResource(R.string.route_tester_inbound_field),
                    )
                    Text(
                        text = stringResource(R.string.route_tester_inbound_field_hint),
                        style = COUITheme.textStyles.caption,
                        color = colors.labelSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp),
                    )
                    val error = errorText
                    if (error != null) {
                        Text(
                            text = error,
                            style = COUITheme.textStyles.bodyS,
                            color = colors.error,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
                        )
                    }
                    if (busy) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                            progress = null,
                        )
                    }
                    BasicComponent(
                        title = stringResource(R.string.route_tester_test),
                        summary = selectedTargetLabel.ifEmpty { null },
                        enabled = routesLoaded && !busy && targetId != null,
                        onClick = { runTest() },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        val result = outcome
        if (result != null) {
            item(key = "result") {
                val colors = COUITheme.colorScheme
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        if (result.message != null) {
                            item(key = "result-message") {
                                Text(
                                    text = result.message,
                                    style = COUITheme.textStyles.bodyM,
                                    color = colors.error,
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                )
                            }
                        } else {
                            item(key = "result-head") {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Text(
                                        text = result.headline,
                                        style = COUITheme.textStyles.bodyM,
                                        color = colors.labelPrimary,
                                    )
                                    if (result.summary.isNotEmpty()) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = result.summary.joinToString("\n"),
                                            style = COUITheme.textStyles.bodyS,
                                            color = colors.labelSecondary,
                                        )
                                    }
                                    val skipped = result.skipped
                                    if (!skipped.isNullOrEmpty()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = skipped,
                                            style = COUITheme.textStyles.caption,
                                            color = colors.labelSecondary,
                                        )
                                    }
                                }
                            }
                            if (result.steps.isNotEmpty()) {
                                item(key = "steps-title") {
                                    Text(
                                        text = stringResource(R.string.route_tester_steps),
                                        style = COUITheme.textStyles.bodyM,
                                        color = colors.labelPrimary,
                                        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                                    )
                                }
                                result.steps.forEachIndexed { index, step ->
                                    item(key = "step-$index") {
                                        Column(
                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                        ) {
                                            Text(
                                                text = step.rule,
                                                style = COUITheme.textStyles.bodyS.copy(
                                                    fontWeight = if (step.deciding) FontWeight.Bold else FontWeight.Normal,
                                                ),
                                                color = colors.labelPrimary,
                                            )
                                            Text(
                                                text = step.action,
                                                style = COUITheme.textStyles.bodyS,
                                                color = colors.labelPrimary,
                                            )
                                            if (step.details.isNotEmpty()) {
                                                Text(
                                                    text = step.details,
                                                    style = COUITheme.textStyles.caption,
                                                    color = colors.labelSecondary,
                                                )
                                            }
                                            Text(
                                                text = step.raw,
                                                style = COUITheme.textStyles.caption,
                                                color = colors.labelSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteTesterField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        label = label,
        singleLine = true,
        showClearButton = true,
        keyboardOptions = keyboardOptions,
    )
}

private fun parseReply(context: Context, reply: JsonObject): RouteTestOutcome {
    val code = reply.string("error_code")
    if (code.isNotEmpty()) {
        val error = when (code) {
            RouteTester.ERROR_ROUTE_GONE -> context.getString(R.string.route_tester_route_gone)
            RouteTester.ERROR_NO_PROFILE -> context.getString(R.string.route_tester_no_profile)
            else -> reply.string("error")
        }
        return RouteTestOutcome(message = context.getString(R.string.route_tester_build_failed, error))
    }
    val result = reply.obj("result")
    val failure = reply.string("error").ifEmpty { result.string("error") }
    if (failure.isNotEmpty()) {
        return RouteTestOutcome(message = context.getString(R.string.route_tester_failed, failure))
    }
    val names = RuleNames(
        origins = reply.array("origins").mapNotNull { item ->
            val origin = item as? JsonObject ?: return@mapNotNull null
            RouteRuleOrigin(
                RouteRuleOriginKind.ofId(origin.string("kind")) ?: RouteRuleOriginKind.PROFILE_RULE,
                origin.int("rule"),
                origin.string("name"),
            )
        },
        outbounds = reply.obj("outbounds").associate { it.key to (it.value as? String).orEmpty() },
        builtWith = reply.string("built_with"),
    )
    val steps = result.array("steps").mapNotNull { it as? JsonObject }
    val action = result.string("action")
    val isFinal = result.bool("is_final")
    val deciding = if (!isFinal) steps.lastOrNull() else null
    val decidingLabel = deciding?.let {
        ruleLabel(context, stepIndex(it), it.string("rule"), names)
    }.orEmpty()
    val headline = when (action) {
        "reject" -> if (decidingLabel.isEmpty()) {
            context.getString(R.string.route_tester_rejected)
        } else {
            context.getString(R.string.route_tester_rejected_by, decidingLabel)
        }

        "hijack-dns" -> if (decidingLabel.isEmpty()) {
            context.getString(R.string.route_tester_dns)
        } else {
            context.getString(R.string.route_tester_dns_by, decidingLabel)
        }

        "error" -> context.getString(
            R.string.route_tester_closed,
            steps.lastOrNull()?.string("error").orEmpty().ifEmpty {
                context.getString(R.string.route_tester_unknown_error)
            },
        )

        else -> {
            val outbound = (listOf(result.string("outbound")) + result.array("outbound_chain").strings())
                .joinToString(" → ") { outboundLabel(it, names) }
            val decision = if (isFinal || decidingLabel.isEmpty()) {
                context.getString(R.string.route_tester_default)
            } else {
                context.getString(R.string.route_tester_matched, decidingLabel)
            }
            outbound + "\n" + decision
        }
    }
    val summary = ArrayList<String>()
    result.string("inbound").takeIf { it.isNotEmpty() }?.let {
        summary.add(context.getString(R.string.route_tester_inbound, it))
    }
    result.string("destination").takeIf { it.isNotEmpty() && !it.startsWith(':') }?.let {
        summary.add(context.getString(R.string.route_tester_destination, it))
    }
    result.string("domain").takeIf { it.isNotEmpty() }?.let {
        summary.add(context.getString(R.string.route_tester_domain, it))
    }
    result.array("addresses").strings().takeIf { it.isNotEmpty() }?.let {
        summary.add(context.getString(R.string.route_tester_addresses, it.joinToString(", ")))
    }
    if (names.builtWith.isNotEmpty()) {
        summary.add(context.getString(R.string.route_tester_built_with, names.builtWith))
    }
    val skippedIds = result.array("skipped").map { (it as? Number)?.toInt() ?: -1 }
    val skipped = if (skippedIds.isEmpty()) {
        null
    } else {
        context.getString(
            R.string.route_tester_skipped,
            skippedIds.joinToString(", ") { ruleLabel(context, it, "", names) },
        )
    }
    val resultSteps = steps.map { step ->
        val index = stepIndex(step)
        val ruleText = step.string("rule")
        val raw = if (ruleText.isEmpty()) {
            "route.rules[$index]"
        } else {
            "route.rules[$index]: $ruleText"
        }
        val detail = step.string("action_detail")
        ResultStep(
            rule = ruleLabel(context, index, ruleText, names),
            action = actionText(context, step, names),
            details = detailsText(context, step),
            raw = if (detail.isEmpty()) raw else "$raw\n$detail",
            deciding = step === deciding,
        )
    }
    return RouteTestOutcome(
        headline = headline,
        summary = summary,
        skipped = skipped,
        steps = resultSteps,
    )
}

private fun stepIndex(step: JsonObject): Int = if (step.contains("index")) step.int("index") else -1

private fun outboundLabel(tag: String, names: RuleNames): String =
    names.outbounds[tag]?.takeIf { it.isNotEmpty() } ?: tag

private fun originLabel(context: Context, origin: RouteRuleOrigin): String = when (origin.kind) {
    RouteRuleOriginKind.PROFILE_RULE -> if (origin.name.isEmpty()) {
        context.getString(R.string.route_tester_rule, origin.profileRule + 1)
    } else {
        context.getString(R.string.route_tester_rule_named, origin.name)
    }

    RouteRuleOriginKind.SNIFF -> context.getString(R.string.route_tester_sniff)
    RouteRuleOriginKind.RESOLVE -> context.getString(R.string.route_tester_resolve)
    RouteRuleOriginKind.DNS_HIJACK -> context.getString(R.string.route_tester_dns_hijack)
    RouteRuleOriginKind.DNS_INBOUND_REJECT -> context.getString(R.string.route_tester_dns_in_guard)
    RouteRuleOriginKind.AD_BLOCK -> context.getString(R.string.route_tester_adblock)
    RouteRuleOriginKind.TUNNEL_GATE -> context.getString(R.string.route_tester_tunnel_gate)
    RouteRuleOriginKind.BLOCK_FINAL -> context.getString(R.string.route_tester_block_final)
}

private fun ruleLabel(context: Context, index: Int, ruleText: String, names: RuleNames): String {
    if (index >= 0 && index < names.origins.size) return originLabel(context, names.origins[index])
    return ruleText.ifEmpty { "route.rules[$index]" }
}

private fun actionText(context: Context, step: JsonObject, names: RuleNames): String {
    val action = step.string("action")
    val detail = step.string("action_detail")
    return when (action) {
        "route", "bypass" -> {
            val tag = actionOutbound(action, detail)
            when {
                tag.isEmpty() -> action
                action == "route" -> context.getString(R.string.route_tester_action_route_to, outboundLabel(tag, names))
                else -> context.getString(R.string.route_tester_action_bypass_to, outboundLabel(tag, names))
            }
        }

        "route-options" -> context.getString(R.string.route_tester_action_route_options)
        "reject" -> context.getString(R.string.route_tester_action_reject)
        "hijack-dns" -> context.getString(R.string.route_tester_action_hijack_dns)
        "sniff" -> context.getString(R.string.route_tester_action_sniff)
        "resolve" -> context.getString(R.string.route_tester_action_resolve)
        else -> detail.ifEmpty { action }
    }
}

/** sing-box describes a route action as "route(<outbound>[,option...])". */
private fun actionOutbound(action: String, detail: String): String {
    val prefix = "$action("
    if (!detail.startsWith(prefix) || !detail.endsWith(")")) return ""
    return detail.substring(prefix.length, detail.length - 1).substringBefore(',').trim()
}

private fun detailsText(context: Context, step: JsonObject): String {
    val lines = ArrayList<String>()
    step.string("matched").takeIf { it.isNotEmpty() }?.let {
        lines.add(context.getString(R.string.route_tester_matched, it))
    }
    if (step.string("action") == "sniff") {
        val protocol = step.string("protocol")
        val domain = step.string("sniffed_domain")
        lines.add(
            when {
                protocol.isEmpty() -> context.getString(R.string.route_tester_found_nothing)
                domain.isEmpty() -> context.getString(R.string.route_tester_found_protocol, protocol)
                else -> context.getString(R.string.route_tester_found_domain, protocol, domain)
            },
        )
    }
    step.array("addresses").strings().takeIf { it.isNotEmpty() }?.let {
        lines.add(context.getString(R.string.route_tester_resolved, it.joinToString(", ")))
    }
    step.string("error").takeIf { it.isNotEmpty() }?.let {
        lines.add(context.getString(R.string.route_tester_error, it))
    }
    step.string("note").takeIf { it.isNotEmpty() }?.let { lines.add(it) }
    return lines.joinToString("\n")
}

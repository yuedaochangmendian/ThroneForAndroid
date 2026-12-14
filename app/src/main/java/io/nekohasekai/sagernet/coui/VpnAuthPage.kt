package io.nekohasekai.sagernet.coui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ButtonPreference
import io.github.suqi8.coui.kmp.preference.InputPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.SagerConnection
import io.nekohasekai.sagernet.bg.VpnAuthClient
import io.nekohasekai.sagernet.bg.VpnAuthState
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.outbound.json.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The sign-in prompt of an OpenVPN/OpenConnect endpoint (the desktop's DialogVpnAuth): the challenge's fields by
 * kind, answered or cancelled through the service, and the refusal when the server rejects the sign-in. The View
 * VpnAuthActivity's Compose replacement; what is typed only ever goes to the service. Back leaves the challenge
 * pending, exactly as the dialog's Back did.
 */
@Composable
fun VpnAuthPage(tag: String, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by VpnAuthClient.state.collectAsStateWithLifecycle()

    // This page's own connection: the shell's foreground connection may be bound to another screen's callbacks.
    val connection = remember { SagerConnection(SagerConnection.CONNECTION_ID_VPN_AUTH, true) }
    var fresh by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        connection.connect(context, object : SagerConnection.Callback {
            override fun stateChanged(state: BaseService.State, profileName: String?, msg: String?) {}
            override fun onServiceConnected(service: io.nekohasekai.sagernet.aidl.ISagerNetService) {}
            override fun cbVpnAuthUpdate() {
                fresh = true
            }
            override fun onBinderDied() {
                connection.disconnect(context)
                connection.connect(context, this)
            }
        })
        onDispose { connection.disconnect(context) }
    }

    var endpointTag by remember { mutableStateOf(tag) }
    var shown by remember { mutableStateOf<VpnAuthState.Challenge?>(null) }
    var shownFailure by remember { mutableStateOf<VpnAuthState.Failure?>(null) }
    var answered by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var closing by remember { mutableStateOf(false) }
    val answers = remember { mutableStateMapOf<String, String>() }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    // The countdown of a timed challenge; an expired one closes with the same hint the dialog gave.
    LaunchedEffect(shown?.key) {
        val challenge = shown ?: return@LaunchedEffect
        if (challenge.deadline <= 0) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            val remaining = challenge.deadline - now / 1000
            if (remaining <= 0) {
                Toast.makeText(context, R.string.vpn_auth_expired, Toast.LENGTH_SHORT).show()
                onDone()
                return@LaunchedEffect
            }
            if (!busy && answered == null) {
                status = context.getString(
                    R.string.vpn_auth_expires_in,
                    if (remaining >= 60) "${remaining / 60}m ${remaining % 60}s" else "${remaining}s",
                )
            }
            delay(1000)
        }
    }

    // The state machine of the View prompt: this endpoint's challenge, else its failure, else the next pending one.
    LaunchedEffect(state, fresh, endpointTag, answered, closing) {
        val current = state ?: return@LaunchedEffect
        if (closing) return@LaunchedEffect
        val challenge = current.challenge(endpointTag)?.takeUnless { it.expired() }
        if (challenge != null) {
            if (challenge.key != answered && challenge.key != shown?.key) {
                shown = challenge
                shownFailure = null
                busy = false
                status = null
                answers.clear()
                when (challenge.kind) {
                    VpnAuthState.KIND_CREDENTIALS -> {
                        answers["username"] = challenge.username
                        answers["password"] = ""
                        answers["secret"] = ""
                    }
                    VpnAuthState.KIND_SECRET -> answers["secret"] = ""
                    VpnAuthState.KIND_FORM -> for (field in challenge.fields) {
                        answers[field.submissionKey] = field.value
                    }
                }
                VpnAuthClient.markPrompted(challenge)
            }
            return@LaunchedEffect
        }
        val failure = current.failure(endpointTag)
        if (failure != null) {
            if (failure != shownFailure) {
                shownFailure = failure
                shown = null
                busy = false
                status = null
            }
            return@LaunchedEffect
        }
        when {
            answered != null -> if (endpointTag in current.connected) onDone()
            shownFailure != null -> onDone()
            else -> {
                val next = current.challenges.firstOrNull { !it.expired() }
                if (next != null) {
                    endpointTag = next.tag
                    shown = null
                } else {
                    if (shown == null) Toast.makeText(context, R.string.vpn_auth_gone, Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }
        }
    }

    fun answerJson(challenge: VpnAuthState.Challenge): String {
        val answer = JsonObject()
        if (challenge.kind == VpnAuthState.KIND_FORM) {
            val values = JsonObject()
            for ((key, value) in answers) values[key] = value
            answer["form_values"] = values
        } else {
            for ((key, value) in answers) answer[key] = value
        }
        return answer.toCompact()
    }

    fun submit(challenge: VpnAuthState.Challenge) {
        if (busy) return
        busy = true
        status = context.getString(R.string.vpn_auth_submitting)
        scope.launch {
            val service = connection.service
            if (service == null) {
                Toast.makeText(context, R.string.vpn_auth_gone, Toast.LENGTH_SHORT).show()
                onDone()
                return@launch
            }
            val error = withContext(Dispatchers.IO) {
                try {
                    service.submitVpnChallenge(challenge.tag, challenge.id, answerJson(challenge)).orEmpty()
                } catch (e: Exception) {
                    e.readableMessage
                }
            }
            if (shown?.key != challenge.key) return@launch
            if (error.isNotEmpty()) {
                busy = false
                status = error
                return@launch
            }
            if (challenge.kind == VpnAuthState.KIND_MESSAGE) {
                onDone()
                return@launch
            }
            answered = challenge.key
            status = null
            // The endpoint settles the answer on its own; give it the same window the dialog did.
            delay(30_000)
            onDone()
        }
    }

    fun cancel(challenge: VpnAuthState.Challenge) {
        if (busy) return
        busy = true
        closing = true
        scope.launch {
            val service = connection.service
            if (service != null) withContext(Dispatchers.IO) {
                runCatching { service.cancelVpnChallenge(challenge.tag, challenge.id) }
            }
            onDone()
        }
    }

    val challenge = shown
    val failure = shownFailure
    // The list scope is not composable: resolve the challenge's message text out here.
    val serverMessage = stringResource(R.string.vpn_auth_server_message)
    val openUrlHint = stringResource(R.string.vpn_auth_open_url_hint)
    val browserUnsupported = stringResource(R.string.vpn_auth_browser_unsupported)
    val unsupportedKind = challenge?.let { stringResource(R.string.vpn_auth_unsupported, it.kind) }
    val message = when {
        challenge == null -> null
        challenge.kind == VpnAuthState.KIND_CREDENTIALS -> null
        challenge.kind == VpnAuthState.KIND_MESSAGE &&
            challenge.message.isEmpty() && challenge.banner.isEmpty() -> serverMessage
        challenge.kind == VpnAuthState.KIND_OPEN_URL && challenge.message.isEmpty() -> openUrlHint
        challenge.kind == VpnAuthState.KIND_BROWSER -> browserUnsupported
        challenge.kind != VpnAuthState.KIND_CREDENTIALS &&
            challenge.kind != VpnAuthState.KIND_SECRET &&
            challenge.kind != VpnAuthState.KIND_FORM &&
            challenge.kind != VpnAuthState.KIND_MESSAGE &&
            challenge.kind != VpnAuthState.KIND_OPEN_URL &&
            challenge.kind != VpnAuthState.KIND_BROWSER -> unsupportedKind
        else -> challenge.message.ifEmpty { null }
    }
    CouiPage(
        title = stringResource(
            when {
                failure != null -> if (failure.authFailed) R.string.vpn_auth_refused else R.string.vpn_auth_failed
                else -> R.string.vpn_auth_title
            },
        ),
        subtitle = challenge?.name ?: failure?.name ?: "",
        modifier = modifier,
        onBack = onDone,
        wide = isWideWindow(),
    ) {
        if (failure != null) {
            item(key = "failure") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        if (failure.error.isNotEmpty()) {
                            item(key = "error") { BasicComponent(summary = failure.error) }
                        }
                        item(key = "hint") { BasicComponent(summary = stringResource(R.string.vpn_auth_refused_hint)) }
                        item(key = "restart") {
                            ButtonPreference(
                                title = stringResource(R.string.vpn_auth_restart),
                                buttonText = stringResource(R.string.vpn_auth_restart),
                                onButtonClick = {
                                    SagerNet.reloadService()
                                    onDone()
                                },
                            )
                        }
                        item(key = "close") {
                            ButtonPreference(
                                title = stringResource(R.string.vpn_auth_close),
                                buttonText = stringResource(R.string.vpn_auth_close),
                                onButtonClick = onDone,
                            )
                        }
                    }
                }
            }
        } else if (challenge != null) {
            item(key = "cat") { PreferenceCategory(title = challenge.name) }
            item(key = "body") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        if (challenge.error.isNotEmpty()) {
                            item(key = "error") { BasicComponent(summary = challenge.error) }
                        }
                        if (challenge.banner.isNotEmpty()) {
                            item(key = "banner") { BasicComponent(summary = challenge.banner) }
                        }
                        if (message != null) {
                            item(key = "message") { BasicComponent(summary = message) }
                        }
                        if (challenge.url.isNotEmpty() &&
                            (challenge.kind == VpnAuthState.KIND_OPEN_URL || challenge.kind == VpnAuthState.KIND_BROWSER ||
                                challenge.kind !in setOf(
                                    VpnAuthState.KIND_CREDENTIALS, VpnAuthState.KIND_SECRET,
                                    VpnAuthState.KIND_FORM, VpnAuthState.KIND_MESSAGE,
                                ))
                        ) {
                            item(key = "url") { BasicComponent(title = challenge.url) }
                        }
                        when (challenge.kind) {
                            VpnAuthState.KIND_CREDENTIALS -> {
                                item(key = "username") {
                                    InputPreference(
                                        value = answers["username"].orEmpty(),
                                        onValueChange = { answers["username"] = it },
                                        title = stringResource(R.string.username),
                                        enabled = !busy,
                                    )
                                }
                                item(key = "password") {
                                    InputPreference(
                                        value = answers["password"].orEmpty(),
                                        onValueChange = { answers["password"] = it },
                                        title = stringResource(R.string.password),
                                        showPasswordToggle = true,
                                        enabled = !busy,
                                    )
                                }
                                item(key = "secret") {
                                    InputPreference(
                                        value = answers["secret"].orEmpty(),
                                        onValueChange = { answers["secret"] = it },
                                        title = challenge.message.ifEmpty { stringResource(R.string.vpn_auth_answer) },
                                        showPasswordToggle = !challenge.echo,
                                        enabled = !busy,
                                    )
                                }
                            }
                            VpnAuthState.KIND_SECRET -> {
                                item(key = "secret") {
                                    InputPreference(
                                        value = answers["secret"].orEmpty(),
                                        onValueChange = { answers["secret"] = it },
                                        title = stringResource(R.string.vpn_auth_answer),
                                        showPasswordToggle = !challenge.echo,
                                        enabled = !busy,
                                    )
                                }
                            }
                            VpnAuthState.KIND_FORM -> {
                                challenge.fields.forEachIndexed { index, field ->
                                    val label = field.label.ifEmpty { field.name }.ifEmpty { field.submissionKey }
                                    when (field.kind) {
                                        VpnAuthState.FIELD_HIDDEN -> Unit
                                        VpnAuthState.FIELD_SELECT -> item(key = "f-$index") {
                                            // The select's options as a choice dialog over the current value.
                                            var pick by remember { mutableStateOf(false) }
                                            val selected = field.options.firstOrNull { it.value == answers[field.submissionKey] }
                                                ?: field.options.firstOrNull()
                                            BasicComponent(
                                                title = label,
                                                summary = selected?.label?.ifEmpty { selected.value } ?: "",
                                                enabled = !busy,
                                                onClick = { pick = true },
                                            )
                                            if (pick) {
                                                CouiChoiceDialog(
                                                    show = true,
                                                    title = label,
                                                    items = field.options.map { it.label.ifEmpty { it.value } },
                                                    onPick = { i ->
                                                        field.options.getOrNull(i)?.let { answers[field.submissionKey] = it.value }
                                                        pick = false
                                                    },
                                                    onDismiss = { pick = false },
                                                )
                                            }
                                        }
                                        else -> item(key = "f-$index") {
                                            InputPreference(
                                                value = answers[field.submissionKey].orEmpty(),
                                                onValueChange = { answers[field.submissionKey] = it },
                                                title = label,
                                                showPasswordToggle = field.kind == VpnAuthState.FIELD_PASSWORD,
                                                enabled = !busy,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        val statusText = status
                        if (statusText != null) {
                            item(key = "status") { BasicComponent(summary = statusText) }
                        }
                    }
                }
            }
            item(key = "actions") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        when (challenge.kind) {
                            VpnAuthState.KIND_MESSAGE -> item(key = "ok") {
                                ButtonPreference(
                                    title = stringResource(R.string.vpn_auth_sign_in),
                                    buttonText = stringResource(android.R.string.ok),
                                    onButtonClick = { submit(challenge) },
                                    enabled = !busy,
                                )
                            }
                            VpnAuthState.KIND_OPEN_URL -> {
                                if (challenge.url.isNotEmpty()) {
                                    item(key = "browser") {
                                        ButtonPreference(
                                            title = stringResource(R.string.vpn_auth_open_browser),
                                            buttonText = stringResource(R.string.vpn_auth_open_browser),
                                            onButtonClick = {
                                                try {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(challenge.url))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                    )
                                                } catch (_: ActivityNotFoundException) {
                                                    Toast.makeText(context, R.string.vpn_auth_no_browser, Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                        )
                                    }
                                }
                                item(key = "done") {
                                    ButtonPreference(
                                        title = stringResource(R.string.vpn_auth_done),
                                        buttonText = stringResource(R.string.vpn_auth_done),
                                        onButtonClick = onDone,
                                    )
                                }
                                item(key = "cancel") {
                                    ButtonPreference(
                                        title = stringResource(android.R.string.cancel),
                                        buttonText = stringResource(android.R.string.cancel),
                                        onButtonClick = { cancel(challenge) },
                                        enabled = !busy,
                                    )
                                }
                            }
                            VpnAuthState.KIND_BROWSER -> item(key = "cancel") {
                                ButtonPreference(
                                    title = stringResource(android.R.string.cancel),
                                    buttonText = stringResource(android.R.string.cancel),
                                    onButtonClick = { cancel(challenge) },
                                    enabled = !busy,
                                )
                            }
                            VpnAuthState.KIND_CREDENTIALS, VpnAuthState.KIND_SECRET, VpnAuthState.KIND_FORM -> {
                                item(key = "sign-in") {
                                    ButtonPreference(
                                        title = stringResource(R.string.vpn_auth_sign_in),
                                        buttonText = stringResource(R.string.vpn_auth_sign_in),
                                        onButtonClick = { submit(challenge) },
                                        enabled = !busy,
                                    )
                                }
                                item(key = "cancel") {
                                    ButtonPreference(
                                        title = stringResource(android.R.string.cancel),
                                        buttonText = stringResource(android.R.string.cancel),
                                        onButtonClick = { cancel(challenge) },
                                        enabled = !busy,
                                    )
                                }
                            }
                            else -> item(key = "cancel") {
                                ButtonPreference(
                                    title = stringResource(android.R.string.cancel),
                                    buttonText = stringResource(android.R.string.cancel),
                                    onButtonClick = { cancel(challenge) },
                                    enabled = !busy,
                                )
                            }
                        }
                        if (answered != null) {
                            item(key = "close") {
                                ButtonPreference(
                                    title = stringResource(R.string.vpn_auth_close),
                                    buttonText = stringResource(R.string.vpn_auth_close),
                                    onButtonClick = onDone,
                                )
                            }
                        }
                    }
                }
            }
        }
        item(key = "tail") { Spacer(Modifier.height(24.dp)) }
    }
}

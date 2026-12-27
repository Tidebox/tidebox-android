package dev.tidebox.app.ui.onboarding

import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.Session
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.Capabilities
import dev.tidebox.app.ui.common.rememberLocalNetworkAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private enum class Step { Welcome, Scan, Manual, Checking, Confirm, Pairing }

/** Result of the capabilities check before pairing. */
private sealed interface ServerCheck {
    data class Ok(val caps: Capabilities) : ServerCheck
    /** `api_revision` 1: no capabilities endpoint (pairing and quick sign-in only). */
    data object Legacy : ServerCheck
}

/** Pairing: scan the QR code, type URL + code, or a tidebox://pair link ([AppGraph.pendingLink]). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(graph: AppGraph) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val scope = rememberCoroutineScope()
    val localNetwork = rememberLocalNetworkAccess()
    var step by rememberSaveable { mutableStateOf(Step.Welcome) }
    var url by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var deviceName by rememberSaveable { mutableStateOf(defaultDeviceName(context)) }
    var error by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf<ServerCheck?>(null) }
    var manualUrl by rememberSaveable { mutableStateOf("") }
    var manualCode by rememberSaveable { mutableStateOf("") }

    fun startCheck(rawUrl: String, rawCode: String) {
        val u = normalizeServerUrl(rawUrl)
        val c = normalizePairingCode(rawCode)
        if (u == null) {
            error = contextRes.getString(R.string.onb_invalid_url)
            return
        }
        if (!isValidPairingCode(c)) {
            error = contextRes.getString(R.string.onb_invalid_code)
            return
        }
        url = u
        code = c
        error = null
        check = null
        step = Step.Checking
        scope.launch {
            try {
                if (!localNetwork.ensure(u)) {
                    error = contextRes.getString(R.string.err_local_network)
                    step = Step.Welcome
                    return@launch
                }
                val caps = apiCall { graph.apiProvider.apiFor(u).capabilities() }
                if (caps.apiVersion != 1) {
                    error = contextRes.getString(R.string.server_incompatible)
                    step = Step.Welcome
                } else {
                    check = ServerCheck.Ok(caps)
                    step = Step.Confirm
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.status == 404) {
                    check = ServerCheck.Legacy
                    step = Step.Confirm
                } else {
                    error = e.userMessage(context)
                    step = Step.Welcome
                }
            } catch (e: Exception) {
                error = e.userMessage(context)
                step = Step.Welcome
            }
        }
    }

    fun pair() {
        val name = deviceName.trim().take(60).ifBlank { Build.MODEL }
        step = Step.Pairing
        error = null
        scope.launch {
            try {
                val body = buildJsonObject {
                    put("code", code)
                    put("name", name)
                    put("platform", "android")
                }
                val r = apiCall { graph.apiProvider.apiFor(url).pair(body) }
                val session = Session(
                    baseUrl = url,
                    token = r.token,
                    deviceId = r.device.id,
                    deviceName = r.device.name.ifBlank { name },
                    userName = r.user.name,
                    userEmail = r.user.email,
                    webdavUrl = r.webdav?.url ?: r.server.webdav?.url,
                    webdavUsername = r.webdav?.username,
                    webdavPassword = r.webdav?.password,
                    uploadsWithToken = r.server.uploads?.deviceToken ?: false,
                    serverName = r.server.name,
                )
                graph.sessions.save(session)
                // This screen leaves composition now: refresh in the app scope.
                graph.appScope.launch { runCatching { graph.server.refresh() } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage(context)
                step = Step.Confirm
            }
        }
    }

    // The phone was turned, or the system closed the app, during the check: what it
    // was doing is gone, so it starts again, unless a link is about to start another.
    val interrupted = remember { step == Step.Checking || step == Step.Pairing }
    LaunchedEffect(Unit) {
        if (!interrupted) return@LaunchedEffect
        if (graph.pendingLink.value == null) startCheck(url, code) else step = Step.Welcome
    }

    // tidebox://pair (or the older cloudspace://pair) links (QR scanned with another app, or tapped).
    val pendingLink by graph.pendingLink.collectAsStateWithLifecycle()
    LaunchedEffect(pendingLink) {
        val link = pendingLink ?: return@LaunchedEffect
        graph.pendingLink.value = null
        val parsed = parsePairLink(link)
        if (parsed != null) {
            startCheck(parsed.first, parsed.second)
        } else {
            error = contextRes.getString(R.string.onb_link_needs_pairing)
        }
    }

    BackHandler(enabled = step == Step.Scan || step == Step.Manual || step == Step.Confirm) {
        step = Step.Welcome
    }

    when (step) {
        Step.Scan -> Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.onb_scan_title)) },
                    navigationIcon = {
                        IconButton(onClick = { step = Step.Welcome }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                        }
                    },
                )
            },
        ) { inner ->
            Column(Modifier.padding(inner).fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    QrScanner(onResult = { text ->
                        val parsed = parsePairLink(Uri.parse(text.trim()))
                        if (parsed != null) {
                            startCheck(parsed.first, parsed.second)
                            true
                        } else {
                            error = contextRes.getString(R.string.onb_not_pairing_qr)
                            false
                        }
                    })
                }
                ScannerHint(
                    text = error ?: stringResource(R.string.onb_scan_hint),
                    action = stringResource(R.string.onb_enter_manually),
                    onAction = { error = null; step = Step.Manual },
                )
            }
        }

        else -> Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                Spacer(Modifier.size(12.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            }
            when (step) {
                Step.Welcome -> WelcomeStep(
                    error = error,
                    onScan = { error = null; step = Step.Scan },
                    onManual = { error = null; step = Step.Manual },
                )

                Step.Manual -> {
                    Text(stringResource(R.string.onb_manual_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.onb_manual_text), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = manualUrl,
                        onValueChange = { manualUrl = it },
                        label = { Text(stringResource(R.string.onb_server_url)) },
                        placeholder = { Text("https://cloud.example.com") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = manualCode,
                        onValueChange = { manualCode = it },
                        label = { Text(stringResource(R.string.onb_pairing_code)) },
                        placeholder = { Text("abcd efgh ijkl …") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (error != null) ErrorText(error!!)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { error = null; step = Step.Welcome }) { Text(stringResource(R.string.action_back)) }
                        Button(
                            enabled = manualUrl.isNotBlank() && manualCode.isNotBlank(),
                            onClick = { startCheck(manualUrl, manualCode) },
                        ) { Text(stringResource(R.string.onb_continue)) }
                    }
                }

                Step.Checking, Step.Pairing -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        CircularProgressIndicator()
                        Text(
                            stringResource(if (step == Step.Checking) R.string.onb_checking else R.string.onb_pairing),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    Text(url, style = MaterialTheme.typography.bodyMedium)
                }

                Step.Confirm -> ConfirmStep(
                    url = url,
                    check = check,
                    deviceName = deviceName,
                    onDeviceName = { deviceName = it.take(60) },
                    error = error,
                    onPair = { pair() },
                    onCancel = { error = null; step = Step.Welcome },
                )

                Step.Scan -> Unit
            }
        }
    }
}

@Composable
private fun WelcomeStep(error: String?, onScan: () -> Unit, onManual: () -> Unit) {
    Text(stringResource(R.string.onb_welcome_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.onb_welcome_text), style = MaterialTheme.typography.bodyMedium)
    if (error != null) ErrorText(error)
    Button(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.onb_scan_qr))
    }
    OutlinedButton(onClick = onManual, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Edit, contentDescription = null)
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.onb_enter_manually))
    }
}

@Composable
private fun ConfirmStep(
    url: String,
    check: ServerCheck?,
    deviceName: String,
    onDeviceName: (String) -> Unit,
    error: String?,
    onPair: () -> Unit,
    onCancel: () -> Unit,
) {
    Text(stringResource(R.string.onb_confirm_title), style = MaterialTheme.typography.titleLarge)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val name = (check as? ServerCheck.Ok)?.caps?.server?.name
            Text(name ?: stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
            Text(url, style = MaterialTheme.typography.bodyMedium)
            if (check is ServerCheck.Ok) {
                Text(
                    stringResource(R.string.onb_server_revision, check.caps.apiRevision),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (check is ServerCheck.Legacy) Warning(stringResource(R.string.onb_legacy_server))
    if (url.startsWith("http://")) Warning(stringResource(R.string.onb_http_warning))
    OutlinedTextField(
        value = deviceName,
        onValueChange = onDeviceName,
        label = { Text(stringResource(R.string.onb_device_name)) },
        supportingText = { Text(stringResource(R.string.onb_device_name_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
    if (error != null) ErrorText(error)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        Button(onClick = onPair, enabled = deviceName.isNotBlank()) { Text(stringResource(R.string.onb_pair)) }
    }
}

@Composable
private fun Warning(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(text, color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Start)
}

/**
 * `tidebox://pair?url=<base url>&code=<code>` -> (url, code), or null. Servers from
 * before the rename to Tidebox show the same link as `cloudspace://pair?...`.
 */
internal fun parsePairLink(uri: Uri): Pair<String, String>? {
    if (!isPairScheme(uri.scheme) || !uri.host.equals("pair", ignoreCase = true)) return null
    val url = runCatching { uri.getQueryParameter("url") }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
    val code = runCatching { uri.getQueryParameter("code") }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
    return url to code
}

/** The schemes of pairing links: tidebox, and cloudspace from before the rename. */
internal fun isPairScheme(scheme: String?): Boolean =
    scheme.equals("tidebox", ignoreCase = true) || scheme.equals("cloudspace", ignoreCase = true)

/** Adds https:// when no scheme was typed, drops the trailing slash; null when unusable. */
internal fun normalizeServerUrl(input: String): String? {
    var s = input.trim()
    if (s.isEmpty()) return null
    if (!s.contains("://")) s = "https://$s"
    s = s.trimEnd('/')
    val uri = Uri.parse(s)
    val scheme = uri.scheme?.lowercase()
    if (scheme != "https" && scheme != "http") return null
    if (uri.host.isNullOrBlank()) return null
    if (!uri.query.isNullOrEmpty() || !uri.fragment.isNullOrEmpty()) return null
    return s
}

/** Strips spaces and dashes and lower-cases, like the server does. */
internal fun normalizePairingCode(input: String): String =
    input.filterNot { it.isWhitespace() || it == '-' }.lowercase()

/** 32 characters of `a-z` and `2-7`. */
internal fun isValidPairingCode(code: String): Boolean =
    code.length == 32 && code.all { it in 'a'..'z' || it in '2'..'7' }

private fun defaultDeviceName(context: android.content.Context): String {
    val name = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
    return (name?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Android").take(60)
}

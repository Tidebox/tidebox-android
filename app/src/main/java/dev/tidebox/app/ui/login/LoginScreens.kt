package dev.tidebox.app.ui.login

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.LoginRequestDetail
import dev.tidebox.app.data.api.LoginRequestInfo
import dev.tidebox.app.data.api.PendingLoginRequest
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.LoadingBox
import dev.tidebox.app.ui.common.MessageBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.LoginApproveRoute
import dev.tidebox.app.ui.nav.LoginRequestsRoute
import dev.tidebox.app.ui.nav.ScanLoginRoute
import dev.tidebox.app.ui.nav.loginSecretOf
import dev.tidebox.app.ui.onboarding.QrScanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Seconds as m:ss. */
private fun mmss(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** A clock that ticks every second while composed. */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

// ---------------------------------------------------------------------------
// Pending list
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginRequestsScreen(nav: AppNavigator) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val graph = nav.graph
    val scope = rememberCoroutineScope()
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    var requests by remember { mutableStateOf<List<PendingLoginRequest>>(emptyList()) }
    var loadedAt by remember { mutableLongStateOf(0L) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var disabled by remember { mutableStateOf(false) }
    var approving by remember { mutableStateOf<PendingLoginRequest?>(null) }
    var approved by remember { mutableStateOf<LoginRequestInfo?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            val r = apiCall { graph.api().pendingLoginRequests() }
            requests = r.loginRequests
            loadedAt = System.currentTimeMillis()
            error = null
            disabled = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.code == "quick_login_disabled") disabled = true else error = e
        } catch (e: Exception) {
            error = e
        }
        loading = false
    }

    // Refresh when the screen is resumed (app back in the foreground) and every 10 s while visible.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                load()
                delay(10_000)
            }
        }
    }
    val now = rememberNow()

    fun deny(req: PendingLoginRequest) {
        busy = true
        scope.launch {
            try {
                apiCall { graph.api().denyLoginRequest(req.id) }
                nav.showMessage(contextRes.getString(R.string.login_denied_done))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            }
            busy = false
            load()
        }
    }

    fun approve(req: PendingLoginRequest, number: Int) {
        busy = true
        scope.launch {
            try {
                val body = buildJsonObject { put("match_number", number) }
                val r = apiCall { graph.api().approveLoginRequest(req.id, body) }
                approved = r.loginRequest ?: LoginRequestInfo(id = req.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            }
            busy = false
            load()
        }
    }

    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.nav_login_requests),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            val visible = requests.filter { it.expiresIn - (now - loadedAt) / 1000 > 0 }
            when {
                !serverState.has(Feature.QUICK_LOGIN) || disabled -> MessageBox(
                    icon = Icons.Outlined.Block,
                    title = stringResource(R.string.err_quick_login_disabled),
                )
                loading -> LoadingBox()
                error != null && requests.isEmpty() -> ErrorBox(error!!, onRetry = { loading = true; scope.launch { load() } })
                else -> dev.tidebox.app.ui.design.RefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = {
                        refreshing = true
                        scope.launch {
                            load()
                            refreshing = false
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(R.string.login_list_intro), style = MaterialTheme.typography.bodyMedium)
                                FilledTonalButton(onClick = { nav.navigate(ScanLoginRoute) }) {
                                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                                    Text(stringResource(R.string.login_scan_qr))
                                }
                            }
                            if (visible.isNotEmpty()) HorizontalDivider()
                        }
                        if (visible.isEmpty()) {
                            item {
                                dev.tidebox.app.ui.design.EmptyState(
                                    icon = Icons.AutoMirrored.Outlined.Login,
                                    title = stringResource(R.string.login_none_pending),
                                    text = stringResource(R.string.login_none_pending_hint),
                                )
                            }
                        }
                        items(visible, key = { it.id }) { req ->
                            val elapsed = (now - loadedAt) / 1000
                            PendingRow(
                                req = req,
                                age = req.ageSeconds + elapsed,
                                remaining = req.expiresIn - elapsed,
                                busy = busy,
                                onApprove = { approving = req },
                                onDeny = { deny(req) },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    approving?.let { req ->
        MatchNumberDialog(
            browser = req.browserFamily,
            onConfirm = { n ->
                approving = null
                approve(req, n)
            },
            onDismiss = { approving = null },
        )
    }
    approved?.let { info ->
        AlertDialog(
            onDismissRequest = { approved = null },
            icon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
            title = { Text(stringResource(R.string.login_approved_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.login_approved_text))
                    RequestDetails(info)
                }
            },
            confirmButton = { TextButton(onClick = { approved = null }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

@Composable
private fun PendingRow(
    req: PendingLoginRequest,
    age: Long,
    remaining: Long,
    busy: Boolean,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(
                    req.browserFamily ?: stringResource(R.string.login_unknown_browser),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.login_age_expires, mmss(age), mmss(remaining)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(if (req.forThisAccount) R.string.login_for_this_account else R.string.login_unbound),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
            OutlinedButton(onClick = onDeny, enabled = !busy) { Text(stringResource(R.string.login_deny)) }
            Button(onClick = onApprove, enabled = !busy) { Text(stringResource(R.string.login_approve)) }
        }
    }
}

/** Approving by id: the user types the number shown in the browser. One attempt. */
@Composable
private fun MatchNumberDialog(browser: String?, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val number = text.toIntOrNull()
    val valid = text.length == 2 && number != null && number in 10..99
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.login_approve_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.login_warning),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
                if (browser != null) Text(stringResource(R.string.login_browser_line, browser))
                Text(stringResource(R.string.login_type_number))
                Text(stringResource(R.string.login_one_attempt), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(2) },
                    label = { Text(stringResource(R.string.login_number)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.headlineMedium,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { if (number != null) onConfirm(number) }) {
                Text(stringResource(R.string.login_approve))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun RequestDetails(info: LoginRequestInfo) {
    val unknown = stringResource(R.string.login_unknown)
    Text(stringResource(R.string.login_detail_browser, info.browser ?: unknown))
    Text(stringResource(R.string.login_detail_system, info.system ?: unknown))
    Text(stringResource(R.string.login_detail_ip, info.ip ?: unknown))
    if (info.createdAt != null) Text(stringResource(R.string.login_detail_time, Format.dateTime(info.createdAt)))
}

// ---------------------------------------------------------------------------
// Approve by scanned secret
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginApproveScreen(nav: AppNavigator, secret: String, scanned: Boolean = false) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val graph = nav.graph
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<LoginRequestDetail?>(null) }
    var loadedAt by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    /** "approved" / "denied" after the user decided here. */
    var outcome by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    // A link that came from outside the app (a VIEW intent) may have been sent by somebody
    // else: approving it needs the number read off the browser, never a single tap.
    var typedNumber by remember { mutableStateOf("") }

    suspend fun load() {
        loading = true
        try {
            detail = apiCall { graph.api().loginRequest(secret) }
            loadedAt = System.currentTimeMillis()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
        loading = false
    }
    LaunchedEffect(secret) { load() }
    val now = rememberNow()

    fun decide(approve: Boolean) {
        busy = true
        actionError = null
        scope.launch {
            try {
                val r = if (approve) {
                    val body = buildJsonObject {
                        if (!scanned) put("match_number", typedNumber.toInt())
                    }
                    apiCall { graph.api().approveLoginRequest(secret, body) }
                } else {
                    apiCall { graph.api().denyLoginRequest(secret) }
                }
                outcome = r.status
                r.loginRequest?.let { info ->
                    detail = LoginRequestDetail(status = r.status, loginRequest = info.copy(matchNumber = null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val left = (e as? ApiException)?.takeIf { it.code == "match_number_mismatch" }?.longField("attempts_left")
                actionError = if (left != null && left > 0) {
                    contextRes.getString(R.string.login_wrong_number_left, left.toInt())
                } else {
                    e.userMessage(context)
                }
                typedNumber = ""
                runCatching { load() }
            }
            busy = false
        }
    }

    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.login_approve_screen_title),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            val d = detail
            when {
                loading && d == null -> LoadingBox()
                error != null && d == null -> {
                    val e = error!!
                    val isFinal = e is ApiException && !e.isTransient
                    MessageBox(
                        icon = Icons.Outlined.Block,
                        title = e.userMessage(context),
                        action = {
                            if (isFinal) {
                                TextButton(onClick = { nav.back() }) { Text(stringResource(R.string.action_close)) }
                            } else {
                                Button(onClick = { scope.launch { load() } }) { Text(stringResource(R.string.action_retry)) }
                            }
                        },
                    )
                }
                d != null -> {
                    val info = d.loginRequest
                    val status = outcome ?: d.status
                    val remaining = (info?.expiresIn ?: 0) - (now - loadedAt) / 1000
                    val expiredLocally = status == "pending" && remaining <= 0
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        when {
                            status == "approved" || status == "consumed" -> StatusCard(
                                Icons.Outlined.CheckCircle,
                                stringResource(if (outcome == "approved") R.string.login_approved_text else R.string.err_login_request_approved),
                            )
                            status == "denied" -> StatusCard(Icons.Outlined.Block, stringResource(if (outcome == "denied") R.string.login_denied_done else R.string.err_login_request_denied))
                            status == "expired" || expiredLocally -> StatusCard(Icons.Outlined.HourglassEmpty, stringResource(R.string.err_login_request_expired))
                        }
                        if (!scanned && status == "pending" && !expiredLocally) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                    Text(stringResource(R.string.login_link_warning), color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                        if (scanned && status == "pending" && !expiredLocally && info?.matchNumber != null) {
                            Card(Modifier.fillMaxWidth()) {
                                Column(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(stringResource(R.string.login_match_number), style = MaterialTheme.typography.titleSmall)
                                    Text(info.matchNumber.toString(), fontSize = 56.sp, fontWeight = FontWeight.Bold)
                                    Text(stringResource(R.string.login_check_same_number), textAlign = TextAlign.Center)
                                }
                            }
                        }
                        if (info != null) {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    RequestDetails(info)
                                    if (status == "pending" && !expiredLocally) {
                                        Text(stringResource(R.string.login_expires_in, mmss(remaining)))
                                    }
                                }
                            }
                        }
                        if (status == "pending" && !expiredLocally) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                    Text(stringResource(R.string.login_warning), color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                            if (!scanned) {
                                Text(stringResource(R.string.login_type_number), style = MaterialTheme.typography.bodyLarge)
                                OutlinedTextField(
                                    value = typedNumber,
                                    onValueChange = { v -> typedNumber = v.filter { it.isDigit() }.take(2) },
                                    label = { Text(stringResource(R.string.login_number)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (actionError != null) Text(actionError!!, color = MaterialTheme.colorScheme.error)
                            val canApprove = !busy && (scanned || typedNumber.length == 2)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
                                OutlinedButton(enabled = !busy, onClick = { decide(false) }) { Text(stringResource(R.string.login_deny)) }
                                Button(enabled = canApprove, onClick = { decide(true) }) { Text(stringResource(R.string.login_approve)) }
                            }
                            if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                        } else {
                            if (actionError != null) Text(actionError!!, color = MaterialTheme.colorScheme.error)
                            Button(onClick = { nav.back() }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.action_done)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

// ---------------------------------------------------------------------------
// Scanner for the browser's QR code
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanLoginScreen(nav: AppNavigator) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val session by nav.graph.sessions.session.collectAsStateWithLifecycle()
    var lastRejected by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    Scaffold(
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.login_scan_title),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                QrScanner(onResult = { text ->
                    val uri = runCatching { Uri.parse(text.trim()) }.getOrNull()
                    val secret = uri?.let { loginSecretOf(it, session?.baseUrl) }
                    if (secret != null) {
                        nav.navController.navigate(LoginApproveRoute(secret, scanned = true)) {
                            popUpTo<ScanLoginRoute> { inclusive = true }
                            launchSingleTop = true
                        }
                        true
                    } else {
                        if (text != lastRejected) {
                            lastRejected = text
                            hint = contextRes.getString(
                                if (uri?.path?.contains("/q/") == true) R.string.link_other_server else R.string.login_not_login_qr,
                            )
                        }
                        false
                    }
                })
            }
            Text(
                hint ?: stringResource(R.string.login_scan_hint),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Banner when requests are waiting
// ---------------------------------------------------------------------------

/** A banner above every screen when sign-in requests are waiting (checked on foreground). */
@Composable
fun LoginRequestsBanner(nav: AppNavigator) {
    val graph = nav.graph
    val session by graph.sessions.session.collectAsStateWithLifecycle()
    val revoked by graph.sessions.revoked.collectAsStateWithLifecycle()
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    var count by remember { mutableStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val paired = session != null && !revoked
    val enabled = serverState.has(Feature.QUICK_LOGIN)

    LaunchedEffect(lifecycle, paired, enabled) {
        if (!paired || !enabled) {
            count = 0
            return@LaunchedEffect
        }
        // Runs when the app comes to the foreground and every 30 s while it stays there.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    count = apiCall { graph.api().pendingLoginRequests() }.loginRequests.count { it.expiresIn > 0 }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Silent: the banner is a hint only.
                }
                delay(30_000)
            }
        }
    }

    val backStack by nav.navController.currentBackStackEntryAsState()
    val dest = backStack?.destination
    val onLoginScreens = dest?.hasRoute(LoginRequestsRoute::class) == true ||
        dest?.hasRoute(LoginApproveRoute::class) == true || dest?.hasRoute(ScanLoginRoute::class) == true
    if (count <= 0 || onLoginScreens || !paired) return

    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth().clickable { nav.navigate(LoginRequestsRoute) },
    ) {
        Row(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(
                pluralStringResource(R.plurals.login_banner, count, count),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.login_review),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

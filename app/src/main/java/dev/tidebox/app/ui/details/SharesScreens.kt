package dev.tidebox.app.ui.details

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileSharesResponse
import dev.tidebox.app.data.api.Share
import dev.tidebox.app.data.api.ShareCounts
import dev.tidebox.app.graph
import dev.tidebox.app.ui.browser.LoadMoreFooter
import dev.tidebox.app.ui.browser.MenuEntry
import dev.tidebox.app.ui.browser.OverflowButton
import dev.tidebox.app.ui.browser.Page
import dev.tidebox.app.ui.browser.PagedViewModel
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.EmptyBox
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.LoadingBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.FileSharesRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

// ---- helpers ------------------------------------------------------------

fun copyToClipboard(context: Context, text: String, nav: AppNavigator) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("Tidebox link", text))
    // Android 13+ shows its own confirmation.
    if (Build.VERSION.SDK_INT < 33) nav.showMessage(context.getString(R.string.copied_to_clipboard))
}

fun shareText(context: Context, text: String, subject: String?) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        if (subject != null) putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    val chooser = Intent.createChooser(send, null)
    if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
}

@Composable
private fun permissionLabel(p: String): String = stringResource(
    when (p) {
        "view" -> R.string.details_perm_view
        "upload" -> R.string.details_perm_upload
        else -> R.string.details_perm_download
    },
)

/** The end of a local day as ISO 8601 with the local offset (the link stops at midnight). */
private fun endOfDayIso(date: LocalDate): String =
    date.atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toOffsetDateTime().truncatedTo(ChronoUnit.SECONDS).toString()

private fun localDateOf(iso: String?): LocalDate? = iso?.let {
    runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
}

@Composable
private fun shareSubtitle(share: Share): String {
    val parts = mutableListOf(permissionLabel(share.permission))
    when {
        share.isExpired -> parts += stringResource(R.string.details_link_expired)
        share.expiresAt != null -> parts += stringResource(R.string.details_link_expires, Format.dateTime(share.expiresAt))
        else -> parts += stringResource(R.string.details_link_no_expiry)
    }
    if (share.hasPassword) parts += stringResource(R.string.details_link_password)
    parts += pluralStringResource(R.plurals.details_link_visits, share.accessCount, share.accessCount)
    if (share.permission == "upload" && share.uploadsCount > 0) {
        parts += pluralStringResource(R.plurals.details_link_uploads, share.uploadsCount, share.uploadsCount)
    }
    if (share.file?.isTrashed == true) parts += stringResource(R.string.details_link_trashed)
    return parts.joinToString(" · ")
}

// ---- links of one item --------------------------------------------------

class FileSharesViewModel(private val graph: AppGraph, private val fileId: String) : ViewModel() {
    var data by mutableStateOf<FileSharesResponse?>(null)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set

    fun load(pull: Boolean = false) {
        if (pull) refreshing = true
        viewModelScope.launch {
            try {
                data = apiCall { graph.api().fileShares(fileId) }
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            } finally {
                refreshing = false
            }
        }
    }

    /** Runs a write and reloads; [onDone] gets the error, if any, and the share. */
    fun write(block: suspend () -> Share?, onDone: (Throwable?, Share?) -> Unit) {
        busy = true
        viewModelScope.launch {
            try {
                val s = block()
                data = apiCall { graph.api().fileShares(fileId) }
                onDone(null, s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onDone(e, null)
            } finally {
                busy = false
            }
        }
    }

    fun create(body: JsonObject, onDone: (Throwable?, Share?) -> Unit) =
        write({ apiCall { graph.api().createShare(body) }.share }, onDone)

    fun update(id: String, body: JsonObject, onDone: (Throwable?, Share?) -> Unit) =
        write({ apiCall { graph.api().updateShare(id, body) }.share }, onDone)

    fun delete(id: String, onDone: (Throwable?, Share?) -> Unit) =
        write({ apiCall { graph.api().deleteShare(id) }; null }, onDone)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileSharesScreen(nav: AppNavigator, fileId: String) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val graph = context.graph
    val vm: FileSharesViewModel = viewModel(key = "file-shares-$fileId") { FileSharesViewModel(graph, fileId) }
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Share?>(null) }
    var creating by remember { mutableStateOf(false) }
    var revoking by remember { mutableStateOf<Share?>(null) }
    val available = serverState.has(Feature.SHARES)
    val data = vm.data

    LaunchedEffect(available) { if (available && vm.data == null) vm.load() }

    val permissions = (serverState.caps?.sharePermissions?.takeIf { it.isNotEmpty() } ?: listOf("view", "download", "upload"))
        .filter { it != "upload" || data?.uploadAvailable == true }

    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.nav_shares),
                scrollBehavior = bar,
                subtitle = data?.file?.name,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
            )
        },
        floatingActionButton = {
            if (available && data != null && data.file?.isTrashed != true) {
                ExtendedFloatingActionButton(
                    onClick = { creating = true },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text(stringResource(R.string.details_new_link)) },
                )
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.SHARES) {
                if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                dev.tidebox.app.ui.design.RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.load(pull = true) }, modifier = Modifier.fillMaxSize()) {
                    val trashed = data?.file?.isTrashed == true
                    when {
                        data == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.load() })
                        data == null -> LoadingBox()
                        data.shares.isEmpty() -> EmptyBox(
                            Icons.Outlined.Link,
                            stringResource(if (trashed) R.string.details_links_trashed_title else R.string.details_no_links),
                            hint = stringResource(if (trashed) R.string.details_links_trashed else R.string.details_no_links_hint),
                        )
                        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 96.dp)) {
                            items(data.shares, key = { it.id }) { share ->
                                ShareCard(
                                    share = share,
                                    onCopy = { copyToClipboard(context, share.url, nav) },
                                    onShare = { shareText(context, share.url, data.file?.name) },
                                    onEdit = { editing = share },
                                    onRevoke = { revoking = share },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        ShareEditorDialog(
            initial = null,
            permissions = permissions,
            onDismiss = { creating = false },
            onSave = { permission, password, _, expiry, _ ->
                creating = false
                val body = buildJsonObject {
                    put("file_id", fileId)
                    put("permission", permission)
                    if (!password.isNullOrEmpty()) put("password", password)
                    if (expiry != null) put("expires_at", expiry)
                }
                vm.create(body) { e, share ->
                    if (e != null) {
                        nav.showError(e)
                    } else if (share != null) {
                        copyToClipboard(context, share.url, nav)
                        nav.showMessage(contextRes.getString(R.string.details_link_created), contextRes.getString(R.string.action_share)) {
                            shareText(context, share.url, data?.file?.name)
                        }
                    }
                }
            },
        )
    }
    editing?.let { share ->
        ShareEditorDialog(
            initial = share,
            permissions = (permissions + share.permission).distinct(),
            onDismiss = { editing = null },
            onSave = { permission, password, removePassword, expiry, expiryChanged ->
                editing = null
                val body = buildJsonObject {
                    if (permission != share.permission) put("permission", permission)
                    if (!password.isNullOrEmpty()) put("password", password)
                    if (removePassword) put("remove_password", true)
                    if (expiryChanged) {
                        if (expiry == null) put("expires_at", JsonNull) else put("expires_at", expiry)
                    }
                }
                if (body.isEmpty()) return@ShareEditorDialog
                vm.update(share.id, body) { e, _ ->
                    if (e != null) nav.showError(e) else nav.showMessage(contextRes.getString(R.string.details_link_updated))
                }
            },
        )
    }
    revoking?.let { share ->
        ConfirmDialog(
            title = stringResource(R.string.details_revoke_title),
            text = stringResource(R.string.details_revoke_text),
            confirmLabel = stringResource(R.string.details_revoke),
            destructive = true,
            onConfirm = {
                vm.delete(share.id) { e, _ ->
                    if (e != null) nav.showError(e) else nav.showMessage(contextRes.getString(R.string.details_link_revoked))
                }
            },
            onDismiss = { revoking = null },
        )
    }
}

@Composable
private fun ShareCard(share: Share, onCopy: () -> Unit, onShare: () -> Unit, onEdit: (() -> Unit)?, onRevoke: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (share.hasPassword) Icons.Outlined.Lock else Icons.Outlined.Link,
                    null,
                    tint = if (share.isExpired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Text(
                    share.url,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
            }
            Text(
                shareSubtitle(share),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.action_copy_link)) }
                IconButton(onClick = onShare) { Icon(Icons.Outlined.Share, stringResource(R.string.action_share)) }
                if (onEdit != null) IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, stringResource(R.string.details_edit_link)) }
                IconButton(onClick = onRevoke) {
                    Icon(Icons.Outlined.LinkOff, stringResource(R.string.details_revoke), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/**
 * Create or edit a link. [onSave] gets (permission, new password or null,
 * remove password, expiry ISO or null = never, expiry changed).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ShareEditorDialog(
    initial: Share?,
    permissions: List<String>,
    onDismiss: () -> Unit,
    onSave: (String, String?, Boolean, String?, Boolean) -> Unit,
) {
    var permission by remember { mutableStateOf(initial?.permission ?: permissions.firstOrNull { it == "download" } ?: permissions.firstOrNull() ?: "download") }
    var password by remember { mutableStateOf("") }
    var removePassword by remember { mutableStateOf(false) }
    val initialDate = remember { localDateOf(initial?.expiresAt) }
    var expiry by remember { mutableStateOf(initialDate) }
    var pickDate by remember { mutableStateOf(false) }
    val passwordValid = password.isEmpty() || password.length in 4..255

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.details_new_link else R.string.details_edit_link)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.details_link_permission), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    permissions.forEach { p ->
                        FilterChip(selected = permission == p, onClick = { permission = p }, label = { Text(permissionLabel(p)) })
                    }
                }
                Text(
                    stringResource(
                        when (permission) {
                            "view" -> R.string.details_perm_view_hint
                            "upload" -> R.string.details_perm_upload_hint
                            else -> R.string.details_perm_download_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; if (it.isNotEmpty()) removePassword = false },
                    label = {
                        Text(
                            stringResource(
                                if (initial?.hasPassword == true) R.string.details_link_new_password else R.string.details_link_password_optional,
                            ),
                        )
                    },
                    singleLine = true,
                    isError = !passwordValid,
                    supportingText = if (!passwordValid) {
                        { Text(stringResource(R.string.details_link_password_length)) }
                    } else null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (initial?.hasPassword == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = removePassword, onCheckedChange = { removePassword = it; if (it) password = "" })
                        Text(stringResource(R.string.details_link_remove_password))
                    }
                }
                Text(stringResource(R.string.details_link_expiry), style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ListItem(
                        headlineContent = {
                            Text(
                                expiry?.let { stringResource(R.string.details_link_expires_on, it.toString()) }
                                    ?: stringResource(R.string.details_link_no_expiry),
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Event, null) },
                        modifier = Modifier.weight(1f).clickable { pickDate = true },
                    )
                    if (expiry != null) {
                        TextButton(onClick = { expiry = null }) { Text(stringResource(R.string.details_link_never)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = passwordValid && permission.isNotEmpty(),
                onClick = {
                    val iso = expiry?.let { endOfDayIso(it) }
                    onSave(permission, password.ifEmpty { null }, removePassword, iso, expiry != initialDate)
                },
            ) { Text(stringResource(if (initial == null) R.string.action_create else R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )

    if (pickDate) {
        val todayUtcMillis = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = expiry?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtcMillis
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        expiry = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    pickDate = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) {
            DatePicker(state = state)
        }
    }
}

// ---- every link of the account -----------------------------------------

class SharesViewModel(graph: AppGraph) : PagedViewModel<Share>(graph) {
    var counts by mutableStateOf<ShareCounts?>(null)
        private set

    override fun keyOf(item: Share): String = item.id

    override suspend fun fetch(cursor: String?): Page<Share> {
        val page = apiCall { graph.api().shares(limit = 200, cursor = cursor) }
        if (cursor == null) counts = page.counts
        return Page(page.items, page.nextCursor)
    }

    fun revoke(share: Share, onDone: (Throwable?) -> Unit) {
        viewModelScope.launch {
            try {
                apiCall { graph.api().deleteShare(share.id) }
                removeItems(setOf(share.id))
                counts = counts?.let { c -> c.copy(total = (c.total - 1).coerceAtLeast(0)) }
                onDone(null)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onDone(e)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharesScreen(nav: AppNavigator) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val graph = context.graph
    val vm: SharesViewModel = viewModel(key = "shares") { SharesViewModel(graph) }
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    var revoking by remember { mutableStateOf<Share?>(null) }
    val available = serverState.has(Feature.SHARES)

    LaunchedEffect(available) { if (available && !vm.loaded) vm.refresh() }
    LaunchedEffect(vm.errorEvent) { vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null } }
    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.nav_shares),
                scrollBehavior = bar,
                subtitle = vm.counts?.takeIf { it.total > 0 }?.let { c -> stringResource(R.string.details_links_counts, c.active, c.total) },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.SHARES) {
                dev.tidebox.app.ui.design.RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
                    when {
                        vm.loading || (!vm.loaded && vm.error == null) -> LoadingBox()
                        vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
                        vm.items.isEmpty() -> EmptyBox(
                            Icons.Outlined.Link,
                            stringResource(R.string.details_no_links_at_all),
                            hint = stringResource(R.string.empty_shares_hint),
                            actionLabel = stringResource(R.string.empty_browse_files),
                            onAction = { nav.selectTab(dev.tidebox.app.ui.nav.Tab.Files) },
                        )
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        ) {
                            items(vm.items, key = { it.id }) { share ->
                                val broken = share.isExpired || share.file?.isTrashed == true
                                ListItem(
                                    headlineContent = {
                                        dev.tidebox.app.ui.design.FileName(share.file?.name ?: share.url, style = MaterialTheme.typography.bodyLarge)
                                    },
                                    supportingContent = { Text(shareSubtitle(share), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    leadingContent = {
                                        dev.tidebox.app.ui.design.RowIcon(
                                            if (share.hasPassword) Icons.Outlined.Lock else Icons.Outlined.Link,
                                            container = if (broken) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                                            content = if (broken) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    },
                                    trailingContent = {
                                        OverflowButton { dismiss ->
                                            MenuEntry(R.string.action_copy_link, Icons.Outlined.ContentCopy, dismiss) {
                                                copyToClipboard(context, share.url, nav)
                                            }
                                            MenuEntry(R.string.action_share, Icons.Outlined.Share, dismiss) {
                                                shareText(context, share.url, share.file?.name)
                                            }
                                            MenuEntry(R.string.details_revoke, Icons.Outlined.LinkOff, dismiss) { revoking = share }
                                        }
                                    },
                                    colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    modifier = Modifier
                                        .animateItem()
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                                        .clickable { share.file?.id?.let { nav.navigate(FileSharesRoute(it)) } },
                                )
                            }
                            item { LoadMoreFooter(vm) }
                        }
                    }
                }
            }
        }
    }

    revoking?.let { share ->
        ConfirmDialog(
            title = stringResource(R.string.details_revoke_title),
            text = stringResource(R.string.details_revoke_text),
            confirmLabel = stringResource(R.string.details_revoke),
            destructive = true,
            onConfirm = {
                vm.revoke(share) { e ->
                    if (e != null) nav.showError(e) else nav.showMessage(contextRes.getString(R.string.details_link_revoked))
                }
            },
            onDismiss = { revoking = null },
        )
    }
}

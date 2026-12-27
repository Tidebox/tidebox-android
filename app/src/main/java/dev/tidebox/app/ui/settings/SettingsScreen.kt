package dev.tidebox.app.ui.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.R
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Api
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.app.ActivityCompat
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.CloudSwitch
import dev.tidebox.app.ui.design.GroupRow
import dev.tidebox.app.ui.design.InfoRow
import dev.tidebox.app.ui.design.ListGroup
import dev.tidebox.app.ui.design.RowIcon
import dev.tidebox.app.ui.design.SwitchRow
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.BackgroundRun
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.Notifications
import dev.tidebox.app.core.ThemeSync
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.apiCallUnit
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.StorageInfo
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.TextInputDialog
import dev.tidebox.app.ui.lock.AppLock
import dev.tidebox.app.ui.lock.findFragmentActivity
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.BackupSettingsRoute
import dev.tidebox.app.ui.nav.LicensesRoute
import dev.tidebox.app.ui.update.UpdatesSection
import dev.tidebox.app.ui.uploads.resetMediaLocationPrompt
import dev.tidebox.app.upload.MediaLocation
import coil3.SingletonImageLoader
import dev.tidebox.app.core.LocalNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(nav: AppNavigator) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val graph = nav.graph
    val scope = rememberCoroutineScope()
    val session by graph.sessions.session.collectAsStateWithLifecycle()
    val server by graph.server.state.collectAsStateWithLifecycle()
    val uploadConflict by graph.settings.uploadConflict.collectAsState(initial = "keep_both")
    val uploadWifiOnly by graph.settings.uploadWifiOnly.collectAsState(initial = false)
    val keepPhotoLocation by graph.settings.keepPhotoLocation.collectAsState(initial = true)
    val offlineWifiOnly by graph.settings.offlineWifiOnly.collectAsState(initial = false)
    val appLock by graph.settings.appLock.collectAsState(initial = false)
    val themeMode by graph.theme.mode.collectAsStateWithLifecycle()
    val backup by graph.settings.backup.collectAsState(initial = dev.tidebox.app.core.BackupConfig())
    val offlineUsed by graph.db.offline().observeStorageUsed().collectAsState(initial = 0L)

    var storage by remember { mutableStateOf<StorageInfo?>(null) }
    var storageError by remember { mutableStateOf<String?>(null) }
    var cacheSize by remember { mutableStateOf<Long?>(null) }
    var cacheReload by remember { mutableIntStateOf(0) }
    var passwordVisible by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var choosingPolicy by remember { mutableStateOf(false) }
    var choosingTheme by remember { mutableStateOf(false) }
    var confirmClearOffline by remember { mutableStateOf(false) }
    var confirmUnpair by remember { mutableStateOf(false) }
    var unpairFailed by remember { mutableStateOf<String?>(null) }
    var unpairing by remember { mutableStateOf(false) }
    var notificationsAllowed by remember { mutableStateOf(Notifications.canPost(context)) }
    var backgroundAllowed by remember { mutableStateOf(BackgroundRun.unrestricted(context)) }

    val hasFiles = server.has(Feature.FILES)
    LaunchedEffect(hasFiles) {
        if (!hasFiles) return@LaunchedEffect
        try {
            storage = apiCall { graph.api().storage() }
            storageError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            storageError = e.userMessage(context)
        }
    }
    LaunchedEffect(cacheReload) {
        cacheSize = withContext(Dispatchers.IO) { dirSize(context.cacheDir) }
    }
    var mediaLocationAllowed by remember { mutableStateOf(MediaLocation.hasPermission(context)) }
    var localNetworkMissing by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        backgroundAllowed = BackgroundRun.unrestricted(context)
        notificationsAllowed = Notifications.canPost(context)
        mediaLocationAllowed = MediaLocation.hasPermission(context)
        scope.launch { localNetworkMissing = session?.let { LocalNetwork.isMissingFor(context, it.baseUrl) } == true }
    }
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        localNetworkMissing = !granted
        // Refused for good: Android shows nothing any more, only its settings can allow it.
        val activity = context.findFragmentActivity()
        if (!granted && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, LocalNetwork.PERMISSION)) {
            LocalNetwork.openAppSettings(context)
        }
    }
    val mediaLocationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        mediaLocationAllowed = MediaLocation.hasPermission(context)
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsAllowed = Notifications.canPost(context)
    }

    val promptTitle = stringResource(R.string.lock_prompt_title)
    val haptics = rememberHaptics()
    val uriHandler = LocalUriHandler.current

    /** Runs [action] after the app-lock prompt when the lock is on (or directly when off). */
    fun withAuth(force: Boolean = false, action: () -> Unit) {
        if (!appLock && !force) {
            action()
            return
        }
        val activity = context.findFragmentActivity() ?: return
        if (!AppLock.isAvailable(context)) {
            if (appLock) action() else nav.showMessage(contextRes.getString(R.string.settings_lock_needs_screen_lock), long = true)
            return
        }
        AppLock.authenticate(activity, promptTitle, null) { ok -> if (ok) action() }
    }

    val bar = rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            CollapsingTopBar(
                title = stringResource(R.string.nav_settings),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
            )
        },
    ) { inner ->
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 32.dp),
        ) {
            val s = session

            // ---- Server ----
            ListGroup(stringResource(R.string.settings_section_server)) {
                InfoRow(stringResource(R.string.settings_server_address), s?.baseUrl ?: "", Icons.Outlined.Dns, oneLine = true)
                if (localNetworkMissing) {
                    GroupRow(
                        title = stringResource(R.string.local_network_blocked),
                        subtitle = stringResource(R.string.local_network_blocked_text),
                        subtitleMaxLines = 4,
                        subtitleColor = MaterialTheme.colorScheme.error,
                        leading = {
                            RowIcon(
                                Icons.Outlined.WarningAmber,
                                container = MaterialTheme.colorScheme.errorContainer,
                                content = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        onClick = { localNetworkLauncher.launch(LocalNetwork.PERMISSION) },
                    )
                }
                InfoRow(stringResource(R.string.settings_server_name), s?.serverName ?: stringResource(R.string.app_name), Icons.Outlined.Cloud)
                InfoRow(
                    stringResource(R.string.settings_server_api),
                    when {
                        server.incompatible -> stringResource(R.string.server_incompatible)
                        server.legacy -> stringResource(R.string.settings_api_legacy)
                        server.caps != null -> stringResource(R.string.settings_api_revision, server.caps!!.apiVersion, server.revision)
                        else -> stringResource(R.string.settings_api_unknown)
                    },
                    Icons.Outlined.Api,
                )
                if (s != null && (s.userName.isNotBlank() || s.userEmail.isNotBlank())) {
                    InfoRow(
                        stringResource(R.string.settings_account),
                        listOf(s.userName, s.userEmail).filter { it.isNotBlank() }.joinToString("\n"),
                        Icons.Outlined.Person,
                    )
                }
            }

            // ---- WebDAV ----
            if (s?.webdavUrl != null && s.webdavPassword != null) {
                ListGroup(stringResource(R.string.settings_section_webdav), footer = stringResource(R.string.settings_webdav_intro)) {
                    CopyRow(stringResource(R.string.settings_webdav_url), s.webdavUrl, Icons.Outlined.Link) {
                        copy(context, s.webdavUrl, false); nav.showMessage(contextRes.getString(R.string.copied_to_clipboard))
                    }
                    s.webdavUsername?.let { user ->
                        CopyRow(stringResource(R.string.settings_webdav_username), user, Icons.Outlined.Person) {
                            copy(context, user, false); nav.showMessage(contextRes.getString(R.string.copied_to_clipboard))
                        }
                    }
                    GroupRow(
                        title = stringResource(R.string.settings_webdav_password),
                        icon = Icons.Outlined.Key,
                        leading = null,
                        subtitle = if (passwordVisible) s.webdavPassword else "\u2022\u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022\u2022",
                        subtitleMaxLines = 1,
                        subtitleOverflow = TextOverflow.MiddleEllipsis,
                        trailing = {
                            Row {
                                IconButton(onClick = {
                                    if (passwordVisible) passwordVisible = false else withAuth { passwordVisible = true }
                                }) {
                                    Icon(
                                        if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        stringResource(if (passwordVisible) R.string.settings_hide else R.string.settings_reveal),
                                    )
                                }
                                IconButton(onClick = {
                                    withAuth {
                                        copy(context, s.webdavPassword, true)
                                        nav.showMessage(contextRes.getString(R.string.copied_to_clipboard))
                                    }
                                }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.action_copy)) }
                            }
                        },
                    )
                }
            } else {
                ListGroup(stringResource(R.string.settings_section_webdav)) {
                    InfoRow(stringResource(R.string.settings_section_webdav), stringResource(R.string.settings_webdav_unavailable), Icons.Outlined.Link)
                }
            }

            // ---- Device ----
            ListGroup(stringResource(R.string.settings_section_device)) {
                val canRename = server.revision >= 2 || server.has(Feature.DEVICE_SETTINGS)
                GroupRow(
                    title = stringResource(R.string.settings_device_name),
                    subtitle = (s?.deviceName ?: "") +
                        (if (!canRename) "\n" + stringResource(R.string.settings_rename_needs_update) else ""),
                    icon = Icons.Outlined.Smartphone,
                    trailing = if (canRename) {
                        { Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.action_rename)) }
                    } else null,
                    onClick = if (canRename) ({ renaming = true }) else null,
                )
            }

            // ---- Storage ----
            ListGroup(stringResource(R.string.settings_section_storage)) {
                if (hasFiles) {
                    val st = storage
                    val usage = when {
                        st != null -> (
                            if (st.quota > 0) {
                                stringResource(R.string.settings_used_of, Format.size(context, st.used), Format.size(context, st.quota))
                            } else {
                                stringResource(R.string.settings_used_no_quota, Format.size(context, st.used))
                            }
                            ) + (st.breakdown?.let {
                            "\n" + stringResource(
                                R.string.settings_breakdown,
                                Format.size(context, it.files),
                                Format.size(context, it.trash),
                                Format.size(context, it.versions),
                            )
                        } ?: "") + (st.diskFree?.let { "\n" + stringResource(R.string.settings_disk_free, Format.size(context, it)) } ?: "")
                        storageError != null -> storageError!!
                        else -> "\u2026"
                    }
                    GroupRow(
                        title = stringResource(R.string.settings_server_usage),
                        subtitle = usage,
                        subtitleMaxLines = 6,
                        icon = Icons.Outlined.Storage,
                    )
                }
                GroupRow(
                    title = stringResource(R.string.settings_cache),
                    subtitle = cacheSize?.let { Format.size(context, it) } ?: "\u2026",
                    icon = Icons.Outlined.Cached,
                    trailing = {
                        TextButton(onClick = {
                            scope.launch {
                                clearCache(context)
                                cacheReload++
                                nav.showMessage(contextRes.getString(R.string.settings_cache_cleared))
                            }
                        }) { Text(stringResource(R.string.settings_clear)) }
                    },
                )
                GroupRow(
                    title = stringResource(R.string.settings_offline_storage),
                    subtitle = Format.size(context, offlineUsed),
                    icon = Icons.Outlined.OfflinePin,
                    trailing = {
                        TextButton(enabled = offlineUsed > 0, onClick = { confirmClearOffline = true }) {
                            Text(stringResource(R.string.settings_clear))
                        }
                    },
                )
                SwitchRow(
                    title = stringResource(R.string.settings_offline_wifi_only),
                    summary = stringResource(R.string.settings_offline_wifi_only_summary),
                    checked = offlineWifiOnly,
                    icon = Icons.Outlined.Wifi,
                ) { v -> scope.launch { graph.settings.setOfflineWifiOnly(v); graph.offline.ensureScheduled() } }
            }

            // ---- Uploads ----
            ListGroup(stringResource(R.string.settings_section_uploads)) {
                GroupRow(
                    title = stringResource(R.string.settings_upload_conflict),
                    subtitle = policyLabel(context, uploadConflict),
                    icon = Icons.Outlined.FileCopy,
                    onClick = { choosingPolicy = true },
                )
                SwitchRow(
                    title = stringResource(R.string.settings_upload_wifi_only),
                    summary = stringResource(R.string.settings_upload_wifi_only_summary),
                    checked = uploadWifiOnly,
                    icon = Icons.Outlined.Wifi,
                ) { v -> scope.launch { graph.settings.setUploadWifiOnly(v); graph.uploads.kick() } }
                val toggleLocation = { v: Boolean ->
                    scope.launch { graph.settings.setKeepPhotoLocation(v) }
                    if (v) {
                        resetMediaLocationPrompt(context)
                        if (!mediaLocationAllowed) mediaLocationLauncher.launch(MediaLocation.permissionsToRequest())
                    }
                }
                // On but without the permission: a problem to fix, so it reads as one.
                val locationDenied = keepPhotoLocation && !mediaLocationAllowed
                GroupRow(
                    title = stringResource(R.string.settings_keep_photo_location),
                    subtitle = stringResource(
                        if (locationDenied) R.string.settings_keep_photo_location_denied
                        else R.string.settings_keep_photo_location_summary,
                    ),
                    subtitleMaxLines = 6,
                    subtitleColor = if (locationDenied) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    leading = {
                        if (locationDenied) {
                            RowIcon(
                                Icons.Outlined.WarningAmber,
                                container = MaterialTheme.colorScheme.errorContainer,
                                content = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        } else {
                            RowIcon(Icons.Outlined.LocationOn)
                        }
                    },
                    trailing = { CloudSwitch(keepPhotoLocation) { v -> toggleLocation(v) } },
                    onClick = {
                        if (locationDenied) {
                            mediaLocationLauncher.launch(MediaLocation.permissionsToRequest())
                        } else {
                            toggleLocation(!keepPhotoLocation)
                        }
                    },
                )
            }

            // ---- Camera backup, security, notifications, language ----
            ListGroup(stringResource(R.string.settings_section_phone)) {
                GroupRow(
                    title = stringResource(R.string.settings_camera_backup),
                    subtitle = if (backup.enabled) {
                        stringResource(R.string.settings_backup_on, backup.folderPath?.ifBlank { stringResource(R.string.root_folder) } ?: "\u2014")
                    } else {
                        stringResource(R.string.settings_backup_off)
                    },
                    icon = Icons.Outlined.PhotoCamera,
                    trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    onClick = { nav.navigate(BackupSettingsRoute) },
                )
                // Backups and uploads with the screen off need the battery exemption (core/BackgroundRun).
                GroupRow(
                    title = stringResource(R.string.background_run_title),
                    subtitle = stringResource(if (backgroundAllowed) R.string.background_run_on else R.string.background_run_off),
                    subtitleMaxLines = 4,
                    subtitleColor = if (backgroundAllowed || !backup.enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    leading = {
                        if (backgroundAllowed || !backup.enabled) {
                            RowIcon(Icons.Outlined.BatteryChargingFull)
                        } else {
                            RowIcon(
                                Icons.Outlined.WarningAmber,
                                container = MaterialTheme.colorScheme.errorContainer,
                                content = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    },
                    onClick = if (backgroundAllowed) null else ({ BackgroundRun.request(context) }),
                )
                SwitchRow(
                    title = stringResource(R.string.settings_app_lock),
                    summary = stringResource(R.string.settings_app_lock_summary),
                    checked = appLock,
                    icon = Icons.Outlined.Fingerprint,
                ) { v ->
                    if (v && !AppLock.isAvailable(context)) {
                        nav.showMessage(contextRes.getString(R.string.settings_lock_needs_screen_lock), long = true)
                    } else {
                        withAuth(force = true) {
                            scope.launch {
                                if (v) AppLock.unlock()
                                graph.settings.setAppLock(v)
                            }
                        }
                    }
                }
                GroupRow(
                    title = stringResource(R.string.settings_notifications),
                    subtitle = stringResource(if (notificationsAllowed) R.string.settings_notifications_on else R.string.settings_notifications_off),
                    icon = Icons.Outlined.Notifications,
                    onClick = {
                        if (!notificationsAllowed && Build.VERSION.SDK_INT >= 33) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            runCatching { context.startActivity(intent) }
                        }
                    },
                )
                // The account's theme, shared with the website (core/ThemeSync).
                if (server.has(Feature.APPEARANCE_SYNC)) {
                    GroupRow(
                        title = stringResource(R.string.settings_theme),
                        subtitle = stringResource(R.string.settings_theme_summary, themeLabel(themeMode)),
                        icon = Icons.Outlined.Palette,
                        onClick = { choosingTheme = true },
                    )
                }
                GroupRow(
                    title = stringResource(R.string.settings_language),
                    subtitle = stringResource(R.string.settings_language_summary),
                    icon = Icons.Outlined.Language,
                    onClick = if (Build.VERSION.SDK_INT >= 33) {
                        {
                            val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            runCatching { context.startActivity(intent) }
                        }
                    } else null,
                )
            }

            // ---- Updates (also the installed version) ----
            UpdatesSection(nav)

            // ---- About ----
            ListGroup(stringResource(R.string.about_section)) {
                GroupRow(
                    title = stringResource(R.string.about_source),
                    subtitle = stringResource(R.string.about_source_summary),
                    icon = Icons.Outlined.Code,
                    onClick = {
                        runCatching { uriHandler.openUri(SOURCE_URL) }
                            .onFailure { nav.showMessage(contextRes.getString(R.string.about_no_browser)) }
                    },
                )
                GroupRow(
                    title = stringResource(R.string.licenses_title),
                    subtitle = stringResource(R.string.licenses_summary),
                    icon = Icons.Outlined.Gavel,
                    trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    onClick = { nav.navigate(LicensesRoute) },
                )
            }

            // ---- Unpair: destructive, on its own ----
            ListGroup(null, Modifier.padding(top = 24.dp), footer = stringResource(R.string.settings_unpair_summary)) {
                GroupRow(
                    title = stringResource(R.string.settings_unpair),
                    titleColor = MaterialTheme.colorScheme.error,
                    enabled = !unpairing,
                    leading = {
                        RowIcon(
                            Icons.Outlined.LinkOff,
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    },
                    onClick = { haptics.reject(); confirmUnpair = true },
                )
            }
        }
    }

    // ---- dialogs ----
    if (renaming) {
        TextInputDialog(
            title = stringResource(R.string.settings_device_name),
            label = stringResource(R.string.field_name),
            initial = session?.deviceName ?: "",
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { name ->
                scope.launch {
                    try {
                        val r = apiCall { graph.api().renameDevice(buildJsonObject { put("name", name.take(60)) }) }
                        graph.sessions.update { it.copy(deviceName = r.device.name) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        nav.showError(e)
                    }
                }
            },
            onDismiss = { renaming = false },
        )
    }
    if (choosingPolicy) {
        val policies = server.policies("upload", listOf("fail", "keep_both", "skip", "replace"))
        AlertDialog(
            onDismissRequest = { choosingPolicy = false },
            title = { Text(stringResource(R.string.settings_upload_conflict)) },
            text = {
                Column {
                    policies.forEach { p ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = p == uploadConflict, role = Role.RadioButton) {
                                    choosingPolicy = false
                                    scope.launch { graph.settings.setUploadConflict(p) }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = p == uploadConflict, onClick = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(policyLabel(context, p))
                                Text(
                                    policyDescription(context, p),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingPolicy = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
    if (choosingTheme) {
        AlertDialog(
            onDismissRequest = { choosingTheme = false },
            title = { Text(stringResource(R.string.settings_theme)) },
            text = {
                Column {
                    listOf(ThemeSync.SYSTEM, ThemeSync.LIGHT, ThemeSync.DARK).forEach { m ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = m == themeMode, role = Role.RadioButton) {
                                    choosingTheme = false
                                    graph.theme.set(m)
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = m == themeMode, onClick = null)
                            Text(themeLabel(m), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingTheme = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
    if (confirmClearOffline) {
        ConfirmDialog(
            title = stringResource(R.string.settings_clear_offline_title),
            text = stringResource(R.string.settings_clear_offline_text),
            confirmLabel = stringResource(R.string.settings_clear),
            destructive = true,
            onConfirm = { scope.launch { graph.offline.clearAll() } },
            onDismiss = { confirmClearOffline = false },
        )
    }
    if (confirmUnpair) {
        ConfirmDialog(
            title = stringResource(R.string.settings_unpair_title),
            text = stringResource(R.string.settings_unpair_text),
            confirmLabel = stringResource(R.string.settings_unpair),
            destructive = true,
            onConfirm = {
                unpairing = true
                scope.launch {
                    try {
                        apiCallUnit { graph.api().unpair() }
                        // The UI leaves this screen while wiping: run it in the app scope.
                        graph.appScope.launch { graph.wipeLocalData() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        if (e.status == 401) {
                            // Already removed on the server.
                            graph.appScope.launch { graph.wipeLocalData() }
                        } else {
                            unpairFailed = e.userMessage(context)
                            unpairing = false
                        }
                    } catch (e: Exception) {
                        unpairFailed = e.userMessage(context)
                        unpairing = false
                    }
                }
            },
            onDismiss = { confirmUnpair = false },
        )
    }
    unpairFailed?.let { msg ->
        AlertDialog(
            onDismissRequest = { unpairFailed = null },
            title = { Text(stringResource(R.string.settings_unpair_failed_title)) },
            text = { Text(stringResource(R.string.settings_unpair_failed_text, msg)) },
            confirmButton = {
                TextButton(onClick = {
                    unpairFailed = null
                    unpairing = true
                    graph.appScope.launch { graph.wipeLocalData() }
                }) { Text(stringResource(R.string.settings_remove_locally), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { unpairFailed = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** A value on one line (shortened in the middle, never wrapped mid-path) with a copy button. */
@Composable
private fun CopyRow(title: String, value: String, icon: ImageVector, onCopy: () -> Unit) {
    GroupRow(
        title = title,
        subtitle = value,
        icon = icon,
        subtitleMaxLines = 1,
        subtitleOverflow = TextOverflow.MiddleEllipsis,
        trailing = {
            IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.action_copy)) }
        },
        onClick = onCopy,
    )
}

@Composable
private fun themeLabel(mode: String): String = stringResource(
    when (mode) {
        ThemeSync.LIGHT -> R.string.settings_theme_light
        ThemeSync.DARK -> R.string.settings_theme_dark
        else -> R.string.settings_theme_system
    },
)

private fun policyLabel(context: Context, policy: String): String = context.getString(
    when (policy) {
        "fail" -> R.string.settings_policy_fail
        "skip" -> R.string.settings_policy_skip
        "replace" -> R.string.settings_policy_replace
        else -> R.string.settings_policy_keep_both
    },
)

private fun policyDescription(context: Context, policy: String): String = context.getString(
    when (policy) {
        "fail" -> R.string.settings_policy_fail_desc
        "skip" -> R.string.settings_policy_skip_desc
        "replace" -> R.string.settings_policy_replace_desc
        else -> R.string.settings_policy_keep_both_desc
    },
)

private fun copy(context: Context, text: String, sensitive: Boolean) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("Tidebox", text)
    if (sensitive) {
        clip.description.extras = PersistableBundle().apply {
            if (Build.VERSION.SDK_INT >= 33) putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            else putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    }
    cm.setPrimaryClip(clip)
}

private fun dirSize(dir: File): Long {
    if (!dir.exists()) return 0
    return dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
}

/** Empties the cache directory (thumbnails, opened files, temporary downloads). */
private suspend fun clearCache(context: Context) {
    runCatching {
        val loader = SingletonImageLoader.get(context)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }
    withContext(Dispatchers.IO) {
        context.cacheDir.listFiles()?.forEach { f ->
            // Coil manages its own directory (cleared above).
            if (f.name != "thumbnails") f.deleteRecursively()
        }
    }
}

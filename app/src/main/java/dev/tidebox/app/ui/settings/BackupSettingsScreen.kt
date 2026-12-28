package dev.tidebox.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.tidebox.app.R
import dev.tidebox.app.backup.BackupPhase
import dev.tidebox.app.backup.BackupRunStats
import dev.tidebox.app.backup.BackupRunStatus
import dev.tidebox.app.backup.BackupStatusStore
import dev.tidebox.app.backup.CameraBackupManager
import dev.tidebox.app.backup.MediaAccess
import dev.tidebox.app.backup.MediaBucket
import dev.tidebox.app.backup.MediaSource
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.BackgroundRun
import dev.tidebox.app.core.BackupConfig
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.CameraBackupSettings
import dev.tidebox.app.data.db.BackupState
import dev.tidebox.app.ui.common.FolderPickerDialog
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.GroupRow
import dev.tidebox.app.ui.design.ListGroup
import dev.tidebox.app.ui.design.RowIcon
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.design.SwitchRow
import dev.tidebox.app.ui.nav.AppNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/** Camera backup settings: off until the user turns it on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSettingsScreen(nav: AppNavigator) {
    val bar = rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            CollapsingTopBar(
                title = stringResource(R.string.backup_title),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = nav::back) },
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.UPLOADS) { BackupContent(nav) }
        }
    }
}

@Composable
private fun BackupContent(nav: AppNavigator) {
    val graph = nav.graph
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val scope = nav.scope
    val config by graph.settings.backup.collectAsStateWithLifecycle(initialValue = BackupConfig())
    val statusStore = remember { BackupStatusStore.get(context) }
    val runStatus by statusStore.status.collectAsStateWithLifecycle()
    val dao = graph.db.backup()
    val uploaded by dao.observeCount(BackupState.UPLOADED).collectAsState(initial = 0)
    val present by dao.observeCount(BackupState.PRESENT).collectAsState(initial = 0)
    val pending by dao.observePendingCount().collectAsState(initial = 0)
    val failed by dao.observeFailedCount().collectAsState(initial = 0)
    val workRunning by remember {
        val wm = WorkManager.getInstance(context)
        combine(CameraBackupManager.ALL_WORK.map { wm.getWorkInfosForUniqueWorkFlow(it) }) { lists ->
            lists.any { list -> list.any { it.state == WorkInfo.State.RUNNING } }
        }
    }.collectAsState(initial = false)

    // Counts the returns to this screen: the photos the app may see can change meanwhile.
    var visits by remember { mutableIntStateOf(0) }
    var access by remember { mutableStateOf(MediaSource.access(context)) }
    var backgroundAllowed by remember { mutableStateOf(BackgroundRun.unrestricted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = MediaSource.access(context)
        backgroundAllowed = BackgroundRun.unrestricted(context)
        visits++
    }
    var buckets by remember { mutableStateOf<List<MediaBucket>?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var enableAfterFolder by remember { mutableStateOf(false) }
    // Access can also be granted just to see the albums: that must not turn the backup on.
    var enableAfterPermission by rememberSaveable { mutableStateOf(false) }
    var askFolder by remember { mutableStateOf(false) }
    var confirmExisting by remember { mutableStateOf(false) }
    var askScope by remember { mutableStateOf(false) }
    var restoreOffer by remember { mutableStateOf<CameraBackupSettings?>(null) }
    var creatingFolder by remember { mutableStateOf(false) }

    suspend fun mirror(cfg: BackupConfig) {
        if (!graph.server.has(Feature.DEVICE_SETTINGS)) return
        val body = buildJsonObject {
            putJsonObject("camera_backup") {
                put("enabled", cfg.enabled && cfg.pausedReason == null)
                put("folder_id", cfg.folderId)
                put("subfolders", cfg.subfolders)
                put("include_videos", cfg.includeVideos)
                put("wifi_only", cfg.wifiOnly)
                put("charging_only", cfg.chargingOnly)
                put("on_conflict", cfg.onConflict)
            }
        }
        try {
            apiCall { graph.api().patchDeviceSettings(body) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (!e.isTransient) nav.showError(e)
        } catch (_: IOException) {
            // Offline: the next backup run reports the configuration again.
        }
    }

    fun save(mirrorToServer: Boolean = true, runAfter: Boolean = false, transform: (BackupConfig) -> BackupConfig) {
        scope.launch {
            graph.settings.updateBackup(transform)
            graph.cameraBackup.reschedule()
            // Start a pass right away (from the app: with its progress notification).
            if (runAfter) graph.cameraBackup.runNow()
            if (mirrorToServer) mirror(graph.settings.backupConfig())
        }
    }

    fun enable() = save(runAfter = true) {
        it.copy(enabled = true, enabledSince = System.currentTimeMillis() / 1000, pausedReason = null)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaSource.access(context)
        val enableNow = enableAfterPermission
        enableAfterPermission = false
        if (access == MediaAccess.NONE) {
            nav.showMessage(contextRes.getString(R.string.backup_permission_denied), long = true)
        } else if (enableNow && !config.enabled) {
            if (config.folderId == null) {
                enableAfterFolder = true
                askFolder = true
            } else {
                enable()
            }
        }
    }

    fun startEnable() {
        when {
            access == MediaAccess.NONE -> {
                enableAfterPermission = true
                permissionLauncher.launch(MediaSource.permissionsToRequest())
            }
            config.folderId == null -> {
                enableAfterFolder = true
                askFolder = true
            }
            else -> enable()
        }
    }

    // A reinstalled app finds its backup settings on the server: offer to restore them once.
    LaunchedEffect(Unit) {
        val local = graph.settings.backupConfig()
        if (statusStore.restoreOffered || local.folderId != null || local.enabled) return@LaunchedEffect
        if (!graph.server.has(Feature.DEVICE_SETTINGS)) return@LaunchedEffect
        val remote = runCatching { apiCall { graph.api().deviceSettings() }.settings.cameraBackup }.getOrNull()
        if (remote?.folderId != null && (remote.folderStatus == null || remote.folderStatus == "ok")) {
            restoreOffer = remote
        }
    }

    LaunchedEffect(access, config.includeVideos, visits) {
        buckets = if (access != MediaAccess.NONE) MediaSource.buckets(context, config.includeVideos) else null
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 32.dp),
    ) {
        config.pausedReason?.let { reason ->
            NoteCard(
                text = stringResource(if (reason == "trashed") R.string.backup_paused_trashed else R.string.backup_paused_missing),
                action = stringResource(R.string.backup_choose_other_folder),
                onAction = { enableAfterFolder = false; showPicker = true },
                warning = true,
            )
        }

        // ---- The main switch ----
        ListGroup(null, footer = stringResource(R.string.backup_intro)) {
            SwitchRow(
                title = stringResource(R.string.settings_camera_backup),
                summary = stringResource(if (config.enabled) R.string.backup_enabled_on else R.string.backup_enabled_off),
                checked = config.enabled,
                icon = Icons.Outlined.PhotoCamera,
                onChange = { on ->
                    // Turning it on first asks which photos: existing ones too (default) or new ones only.
                    if (on) askScope = true else save { it.copy(enabled = false, enabledSince = 0) }
                },
            )
        }

        if (access == MediaAccess.PARTIAL) {
            NoteCard(
                text = stringResource(R.string.backup_partial_access),
                action = stringResource(R.string.backup_allow_all),
                onAction = { permissionLauncher.launch(MediaSource.permissionsToRequest()) },
                warning = true,
                secondAction = stringResource(R.string.backup_open_settings),
                onSecondAction = { openAppSettings(context) },
            )
        } else if (access == MediaAccess.NONE && config.enabled) {
            NoteCard(
                text = stringResource(R.string.backup_permission_missing),
                action = stringResource(R.string.backup_grant),
                onAction = { permissionLauncher.launch(MediaSource.permissionsToRequest()) },
                warning = true,
            )
        }
        // Android stops a restricted app's backup when the phone is locked (core/BackgroundRun).
        if (config.enabled && !backgroundAllowed) {
            NoteCard(
                text = stringResource(R.string.background_run_off),
                action = stringResource(R.string.background_limited_action),
                onAction = { BackgroundRun.request(context) },
                warning = true,
            )
        }

        // ---- Status ----
        val busy = workRunning || runStatus.running
        StatusCard(
            busy = busy,
            enabled = config.enabled,
            title = when {
                busy -> phaseText(runStatus)
                runStatus.lastRunAt > 0 -> stringResource(R.string.backup_last_run, Format.dateTimeMillis(runStatus.lastRunAt))
                else -> stringResource(R.string.backup_never_run)
            },
            // Where the photos go (on/off is already on the switch above).
            subtitle = when {
                config.folderId == null -> stringResource(R.string.backup_folder_none)
                config.folderPath.isNullOrEmpty() -> stringResource(R.string.root_folder)
                else -> config.folderPath!!
            },
            progress = if (busy && runStatus.total > 0) runStatus.done.toFloat() / runStatus.total else null,
            error = runStatus.lastError?.let { stringResource(R.string.backup_last_error, it) },
            uploaded = uploaded,
            present = present,
            pending = pending,
            failed = failed,
            canRun = config.enabled && config.folderId != null && config.pausedReason == null && access != MediaAccess.NONE &&
                (config.allAlbums || config.buckets.isNotEmpty()),
            onRun = {
                if (busy) {
                    nav.showMessage(contextRes.getString(R.string.backup_already_running))
                } else {
                    graph.cameraBackup.runNow()
                    nav.showMessage(contextRes.getString(R.string.backup_started))
                }
            },
        )
        runStatus.stats?.let { stats ->
            RunStatsCard(stats, onIncludeOld = { confirmExisting = true }.takeIf { !config.includeExisting })
        }

        // ---- Destination ----
        ListGroup(stringResource(R.string.backup_section_destination)) {
            GroupRow(
                title = stringResource(R.string.backup_folder),
                subtitle = when {
                    config.folderId == null -> stringResource(R.string.backup_folder_none)
                    config.folderPath.isNullOrEmpty() -> stringResource(R.string.root_folder)
                    else -> config.folderPath!!
                },
                icon = Icons.Outlined.Folder,
                trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                onClick = { enableAfterFolder = false; showPicker = true },
            )
            GroupRow(
                title = stringResource(R.string.backup_create_default_folder, defaultFolderPath(nav)),
                icon = Icons.Outlined.CreateNewFolder,
                enabled = !creatingFolder,
                onClick = {
                    creatingFolder = true
                    scope.launch {
                        createDefaultFolder(nav)?.let { (id, path) ->
                            save { it.copy(folderId = id, folderPath = path, pausedReason = null) }
                        }
                        creatingFolder = false
                    }
                },
            )
        }

        // ---- Albums ----
        AlbumsGroup(
            albums = buckets,
            config = config,
            onGrant = { permissionLauncher.launch(MediaSource.permissionsToRequest()) },
            // Only stored: the server does not keep the albums, and a running backup reads
            // them before every photo (scheduling it again would stop it halfway).
            onChange = { transform -> scope.launch { graph.settings.updateBackup(transform) } },
        )

        // ---- Options ----
        ListGroup(stringResource(R.string.backup_section_options)) {
            SwitchRow(stringResource(R.string.settings_upload_wifi_only), null, config.wifiOnly, Icons.Outlined.Wifi) { v ->
                save { it.copy(wifiOnly = v) }
            }
            SwitchRow(stringResource(R.string.backup_charging_only), null, config.chargingOnly, Icons.Outlined.BatteryChargingFull) { v ->
                save { it.copy(chargingOnly = v) }
            }
            SwitchRow(stringResource(R.string.backup_include_videos), null, config.includeVideos, Icons.Outlined.Videocam) { v ->
                save { it.copy(includeVideos = v) }
            }
            SwitchRow(
                stringResource(R.string.backup_include_existing),
                stringResource(R.string.backup_include_existing_hint),
                config.includeExisting,
                Icons.Outlined.History,
            ) { v -> if (v) confirmExisting = true else save(mirrorToServer = false) { it.copy(includeExisting = false) } }
        }

        // ---- Folders on the server ----
        ListGroup(stringResource(R.string.backup_section_subfolders)) {
            RadioRow(stringResource(R.string.backup_subfolders_year_month), null, Icons.Outlined.CalendarMonth, config.subfolders == "year_month") {
                save { it.copy(subfolders = "year_month") }
            }
            RadioRow(stringResource(R.string.backup_subfolders_none), null, Icons.Outlined.FolderOpen, config.subfolders == "none") {
                save { it.copy(subfolders = "none") }
            }
        }

        // ---- When the name is taken (same labels as Settings > Uploads) ----
        ListGroup(stringResource(R.string.settings_upload_conflict)) {
            RadioRow(
                stringResource(R.string.settings_policy_keep_both),
                stringResource(R.string.settings_policy_keep_both_desc),
                Icons.Outlined.FileCopy,
                config.onConflict == "keep_both",
            ) { save { it.copy(onConflict = "keep_both") } }
            RadioRow(
                stringResource(R.string.settings_policy_skip),
                stringResource(R.string.settings_policy_skip_desc),
                Icons.Outlined.SkipNext,
                config.onConflict == "skip",
            ) { save { it.copy(onConflict = "skip") } }
        }
    }

    if (askFolder) {
        AlertDialog(
            onDismissRequest = { askFolder = false; enableAfterFolder = false },
            title = { Text(stringResource(R.string.backup_folder)) },
            text = { Text(stringResource(R.string.backup_ask_folder)) },
            confirmButton = {
                TextButton(onClick = {
                    askFolder = false
                    // Read now: save() applies the change later, after the flag is reset below.
                    val enableNow = enableAfterFolder
                    scope.launch {
                        createDefaultFolder(nav)?.let { (id, path) ->
                            save(runAfter = enableNow) {
                                it.copy(
                                    folderId = id,
                                    folderPath = path,
                                    pausedReason = null,
                                    enabled = enableNow || it.enabled,
                                    enabledSince = if (enableNow) System.currentTimeMillis() / 1000 else it.enabledSince,
                                )
                            }
                        }
                        enableAfterFolder = false
                    }
                }) { Text(stringResource(R.string.backup_create_default_folder, defaultFolderPath(nav))) }
            },
            dismissButton = {
                TextButton(onClick = { askFolder = false; showPicker = true }) { Text(stringResource(R.string.backup_pick_folder)) }
            },
        )
    }

    if (showPicker) {
        FolderPickerDialog(
            title = stringResource(R.string.backup_folder),
            confirmLabel = stringResource(R.string.action_choose_here),
            onPicked = { picked ->
                val folderId = picked.folderId
                if (folderId == null) {
                    // The backup needs a folder of its own (folder_id null means "not set up").
                    nav.showMessage(contextRes.getString(R.string.backup_root_not_allowed), long = true)
                } else {
                    showPicker = false
                    val enableNow = enableAfterFolder
                    enableAfterFolder = false
                    save(runAfter = enableNow) {
                        it.copy(
                            folderId = folderId,
                            folderPath = picked.label,
                            pausedReason = null,
                            enabled = enableNow || it.enabled,
                            enabledSince = if (enableNow) System.currentTimeMillis() / 1000 else it.enabledSince,
                        )
                    }
                }
            },
            onDismiss = { showPicker = false; enableAfterFolder = false },
        )
    }

    if (askScope) {
        var all by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { askScope = false },
            title = { Text(stringResource(R.string.backup_scope_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScopeOption(stringResource(R.string.backup_scope_all), stringResource(R.string.backup_scope_all_hint), all) { all = true }
                    ScopeOption(stringResource(R.string.backup_scope_new), stringResource(R.string.backup_scope_new_hint), !all) { all = false }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askScope = false
                    val includeExisting = all
                    scope.launch {
                        graph.settings.updateBackup { it.copy(includeExisting = includeExisting) }
                        startEnable()
                    }
                }) { Text(stringResource(R.string.backup_scope_continue)) }
            },
            dismissButton = { TextButton(onClick = { askScope = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (confirmExisting) {
        AlertDialog(
            onDismissRequest = { confirmExisting = false },
            title = { Text(stringResource(R.string.backup_include_existing)) },
            text = { Text(stringResource(R.string.backup_include_existing_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmExisting = false
                    save(mirrorToServer = false, runAfter = config.enabled) { it.copy(includeExisting = true) }
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { confirmExisting = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    restoreOffer?.let { remote ->
        AlertDialog(
            onDismissRequest = { restoreOffer = null; statusStore.restoreOffered = true },
            title = { Text(stringResource(R.string.backup_restore_title)) },
            text = { Text(stringResource(R.string.backup_restore_text, remote.folderPath?.ifEmpty { null } ?: stringResource(R.string.root_folder))) },
            confirmButton = {
                TextButton(onClick = {
                    restoreOffer = null
                    statusStore.restoreOffered = true
                    save(mirrorToServer = false) {
                        it.copy(
                            folderId = remote.folderId,
                            folderPath = remote.folderPath,
                            subfolders = if (remote.subfolders == "none") "none" else "year_month",
                            includeVideos = remote.includeVideos,
                            wifiOnly = remote.wifiOnly,
                            chargingOnly = remote.chargingOnly,
                            onConflict = if (remote.onConflict == "skip") "skip" else "keep_both",
                        )
                    }
                    if (remote.enabled) {
                        if (access == MediaAccess.NONE) {
                            enableAfterPermission = true
                            permissionLauncher.launch(MediaSource.permissionsToRequest())
                        } else {
                            enable()
                        }
                    }
                }) { Text(stringResource(R.string.backup_restore_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { restoreOffer = null; statusStore.restoreOffered = true }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun defaultFolderPath(nav: AppNavigator): String {
    val device = (nav.graph.sessions.current?.deviceName ?: "Android")
        .replace('/', '-').replace('\\', '-').trim().ifEmpty { "Android" }.take(60)
    return "Camera Uploads/$device"
}

/** POST folders/ensure for "Camera Uploads/<device>"; returns (id, display path) or null on error. */
private suspend fun createDefaultFolder(nav: AppNavigator): Pair<String, String>? {
    val path = defaultFolderPath(nav)
    return try {
        val body = buildJsonObject {
            put("parent_id", null as String?)
            putJsonArray("paths") { add(path) }
        }
        val folders = apiCall { nav.graph.api().ensureFolders(body) }.folders
        val id = folders[path] ?: return null
        id to path.replace("/", " / ")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        nav.showError(e)
        null
    }
}

@Composable
private fun RadioRow(title: String, subtitle: String?, icon: ImageVector, selected: Boolean, onSelect: () -> Unit) {
    GroupRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        trailing = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
    )
}

/**
 * Which albums are backed up: all of them with one tap (the ones added later
 * too), or the ones ticked in the list, which opens on request.
 */
@Composable
private fun AlbumsGroup(
    albums: List<MediaBucket>?,
    config: BackupConfig,
    onGrant: () -> Unit,
    onChange: ((BackupConfig) -> BackupConfig) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    ListGroup(stringResource(R.string.backup_section_albums)) {
        if (albums == null) {
            GroupRow(
                title = stringResource(R.string.backup_grant),
                subtitle = stringResource(R.string.backup_albums_need_permission),
                icon = Icons.Outlined.PhotoLibrary,
                trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                onClick = onGrant,
            )
            return@ListGroup
        }
        val chosen = albums.count { config.allAlbums || it.id in config.buckets }
        val all = when {
            config.allAlbums -> ToggleableState.On
            chosen > 0 -> ToggleableState.Indeterminate
            else -> ToggleableState.Off
        }
        GroupRow(
            title = stringResource(R.string.backup_albums_all),
            subtitle = when (all) {
                ToggleableState.On -> stringResource(R.string.backup_albums_all_hint)
                ToggleableState.Indeterminate -> stringResource(R.string.backup_albums_some, chosen, albums.size)
                ToggleableState.Off -> stringResource(R.string.backup_albums_none)
            },
            subtitleColor = if (all == ToggleableState.Off) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            icon = Icons.Outlined.PhotoLibrary,
            trailing = { TriStateCheckbox(state = all, onClick = null) },
            modifier = Modifier.triStateToggleable(state = all, role = Role.Checkbox) {
                val on = all != ToggleableState.On
                // Nothing ticked: show what there is to choose from.
                if (!on) open = true
                onChange { it.copy(allAlbums = on, buckets = emptySet()) }
            },
        )
        GroupRow(
            title = stringResource(if (open) R.string.backup_albums_hide else R.string.backup_albums_choose),
            icon = Icons.Outlined.Checklist,
            trailing = { Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
            onClick = { open = !open },
        )
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                albums.forEach { album ->
                    val checked = config.allAlbums || album.id in config.buckets
                    GroupRow(
                        title = album.name,
                        leading = { AlbumCover(album) },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    album.count.toString(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(start = 8.dp))
                            }
                        },
                        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { on ->
                            onChange { c ->
                                // Taking one off "all" leaves the others ticked.
                                val now = if (c.allAlbums) albums.mapTo(HashSet()) { it.id } else c.buckets
                                c.copy(allAlbums = false, buckets = if (on) now + album.id else now - album.id)
                            }
                        }),
                    )
                }
            }
        }
    }
}

/** The newest photo of an album, to recognise it at a glance. */
@Composable
private fun AlbumCover(album: MediaBucket) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { 40.dp.roundToPx() }
    val picture by produceState<ImageBitmap?>(null, album.cover) {
        value = album.cover?.let { MediaSource.thumbnail(context, it, px) }?.asImageBitmap()
    }
    picture?.let {
        Image(it, null, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
    } ?: RowIcon(Icons.Outlined.PhotoAlbum)
}

/** A rounded note above the settings (a missing permission, a paused backup). */
@Composable
private fun NoteCard(
    text: String,
    action: String,
    onAction: () -> Unit,
    warning: Boolean = false,
    secondAction: String? = null,
    onSecondAction: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val container = if (warning) scheme.errorContainer else scheme.secondaryContainer
    val content = if (warning) scheme.onErrorContainer else scheme.onSecondaryContainer
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(container)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Outlined.Info, null, tint = content)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = content)
            // Two long labels do not fit on one line: the second one goes below.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onAction) { Text(action) }
                if (secondAction != null) TextButton(onClick = onSecondAction) { Text(secondAction, color = content) }
            }
        }
    }
}

/**
 * The status of the backup on one card: what it is doing or when it last
 * ran, the counters and "Back up now".
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatusCard(
    busy: Boolean,
    enabled: Boolean,
    title: String,
    subtitle: String,
    progress: Float?,
    error: String?,
    uploaded: Int,
    present: Int,
    pending: Int,
    failed: Int,
    canRun: Boolean,
    onRun: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.backup_section_status),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary,
            modifier = Modifier.padding(start = 32.dp, top = 20.dp, bottom = 8.dp),
        )
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(scheme.secondaryContainer)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when {
                            busy -> Icons.Outlined.CloudSync
                            enabled -> Icons.Outlined.CloudDone
                            else -> Icons.Outlined.CloudOff
                        },
                        null,
                        tint = scheme.onPrimary,
                    )
                }
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.onSecondaryContainer)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSecondaryContainer.copy(alpha = 0.75f))
                }
            }
            if (busy) {
                if (progress != null) {
                    LinearWavyProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (error != null) {
                Text(error, style = MaterialTheme.typography.bodyMedium, color = scheme.error)
            }
            // As tall as the tallest one: a label can take two lines.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tile = Modifier.weight(1f).fillMaxHeight()
                StatTile(uploaded, stringResource(R.string.backup_count_uploaded), tile)
                StatTile(present, stringResource(R.string.backup_count_present), tile)
                StatTile(pending, stringResource(R.string.backup_count_pending), tile)
                if (failed > 0) StatTile(failed, stringResource(R.string.backup_count_failed), tile, error = true)
            }
            FilledTonalButton(
                enabled = canRun,
                onClick = onRun,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.surfaceContainerLowest.copy(alpha = 0.6f)),
            ) {
                Icon(Icons.Outlined.Backup, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.backup_now))
            }
        }
    }
}

@Composable
private fun StatTile(value: Int, label: String, modifier: Modifier = Modifier, error: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerLowest.copy(alpha = 0.6f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            value.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = if (error) scheme.error else scheme.onSurface,
            maxLines = 1,
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The app's page in the system settings (Permissions > Photos and videos > Always allow all). */
private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Composable
private fun ScopeOption(title: String, hint: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun phaseText(status: BackupRunStatus): String = when (status.phase) {
    BackupPhase.HASHING -> stringResource(R.string.backup_phase_hashing, status.done + 1, status.total)
    BackupPhase.CHECKING -> stringResource(R.string.backup_phase_checking, status.done, status.total)
    BackupPhase.UPLOADING -> stringResource(R.string.backup_phase_uploading, status.done + 1, status.total)
    BackupPhase.SCANNING -> stringResource(R.string.backup_phase_scanning)
    BackupPhase.IDLE -> stringResource(R.string.backup_running)
}

/** What the last run saw: found, left out, already on the server, uploaded, failed, given up (with why). */
@Composable
private fun RunStatsCard(stats: BackupRunStats, onIncludeOld: (() -> Unit)?) {
    Box(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.backup_last_run_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.backup_stat_found, stats.found))
            if (stats.partialAccess) {
                Text(stringResource(R.string.backup_stat_partial), color = MaterialTheme.colorScheme.error)
            }
            if (stats.beforeStart > 0) {
                Text(stringResource(R.string.backup_stat_before_start, stats.beforeStart))
                if (onIncludeOld != null) TextButton(onClick = onIncludeOld) { Text(stringResource(R.string.backup_include_them)) }
            }
            Text(stringResource(R.string.backup_stat_on_server, stats.onServer))
            Text(stringResource(R.string.backup_stat_backed_up, stats.backedUp))
            Text(stringResource(R.string.backup_stat_run, stats.uploaded, stats.queued))
            Text(stringResource(R.string.backup_stat_pending, stats.pending))
            if (stats.failed > 0) {
                Text(stringResource(R.string.backup_stat_failed, stats.failed), color = MaterialTheme.colorScheme.error)
            }
            if (stats.skipped > 0) Text(stringResource(R.string.backup_stat_skipped, stats.skipped), color = MaterialTheme.colorScheme.error)
            stats.reasons.entries.sortedByDescending { it.value }.take(5).forEach { (reason, count) ->
                Text(
                    stringResource(R.string.backup_stat_reason, reasonLabel(reason), count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            if (stats.interrupted) {
                Text(
                    stringResource(R.string.backup_stat_interrupted),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun reasonLabel(reason: String): String = when (reason) {
    "read_error" -> stringResource(R.string.backup_reason_read_error)
    "too_large" -> stringResource(R.string.backup_reason_too_large)
    "unknown" -> stringResource(R.string.backup_reason_unknown)
    else -> reason
}

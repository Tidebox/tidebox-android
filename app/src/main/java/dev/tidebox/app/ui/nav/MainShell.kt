package dev.tidebox.app.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.activity.compose.BackHandler
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import dev.tidebox.app.ui.lock.AppLock
import dev.tidebox.app.ui.lock.findFragmentActivity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.LocalNetwork
import dev.tidebox.app.ui.browser.BrowserScreen
import dev.tidebox.app.ui.browser.RecentScreen
import dev.tidebox.app.ui.browser.SearchScreen
import dev.tidebox.app.ui.browser.SharedWithMeScreen
import dev.tidebox.app.ui.browser.StarredScreen
import dev.tidebox.app.ui.browser.TrashScreen
import dev.tidebox.app.ui.common.rememberLocalNetworkAccess
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.details.DetailsScreen
import dev.tidebox.app.ui.details.FileSharesScreen
import dev.tidebox.app.ui.details.SharesScreen
import dev.tidebox.app.ui.login.LoginApproveScreen
import dev.tidebox.app.ui.login.LoginRequestsBanner
import dev.tidebox.app.ui.login.LoginRequestsScreen
import dev.tidebox.app.ui.login.ScanLoginScreen
import dev.tidebox.app.ui.photos.AlbumScreen
import dev.tidebox.app.ui.photos.AutoAlbumScreen
import dev.tidebox.app.ui.photos.BurstCleanupScreen
import dev.tidebox.app.ui.photos.PersonScreen
import dev.tidebox.app.ui.photos.PhotosScreen
import dev.tidebox.app.ui.settings.BackupSettingsScreen
import dev.tidebox.app.ui.settings.LicenseScreen
import dev.tidebox.app.ui.settings.LicensesScreen
import dev.tidebox.app.ui.settings.OfflineScreen
import dev.tidebox.app.ui.settings.SettingsScreen
import dev.tidebox.app.ui.theme.LocalReduceMotion
import dev.tidebox.app.ui.update.UpdateBanner
import dev.tidebox.app.ui.uploads.ShareReceiveScreen
import dev.tidebox.app.ui.uploads.UploadsScreen
import dev.tidebox.app.ui.viewer.ImageViewerScreen
import dev.tidebox.app.ui.viewer.PdfScreen
import dev.tidebox.app.ui.viewer.PlayerScreen
import kotlinx.coroutines.launch

/** Navigation slide (push and Back), tab cross-fade and viewer close, in milliseconds. */
private const val NAV_SLIDE_MS = 300
private const val TAB_FADE_MS = 150
private const val VIEWER_FADE_MS = 250

/** Destinations that own the whole screen: no bottom bar. */
private fun NavDestination.isFullScreen(): Boolean =
    hasRoute(ImageViewerRoute::class) || hasRoute(PlayerRoute::class) || hasRoute(PdfRoute::class) ||
        hasRoute(ScanLoginRoute::class) || hasRoute(ShareReceiveRoute::class) || hasRoute(LoginApproveRoute::class)

/** The tab a destination belongs to, or null when it can be reached from several. */
private fun tabOf(entry: NavBackStackEntry): Tab? {
    val d = entry.destination
    return when {
        d.hasRoute(FolderRoute::class) -> if (entry.toRoute<FolderRoute>().folderId == null) Tab.Files else null
        d.hasRoute(PhotosRoute::class) || d.hasRoute(AlbumRoute::class) || d.hasRoute(AutoAlbumRoute::class) ||
            d.hasRoute(PersonRoute::class) || d.hasRoute(BurstsRoute::class) -> Tab.Photos
        d.hasRoute(SharesRoute::class) -> Tab.Shares
        d.hasRoute(SharedWithMeRoute::class) -> Tab.SharedWithMe
        d.hasRoute(MoreRoute::class) || d.hasRoute(RecentRoute::class) || d.hasRoute(StarredRoute::class) ||
            d.hasRoute(OfflineRoute::class) || d.hasRoute(TrashRoute::class) || d.hasRoute(UploadsRoute::class) ||
            d.hasRoute(LoginRequestsRoute::class) || d.hasRoute(SettingsRoute::class) || d.hasRoute(BackupSettingsRoute::class) ||
            d.hasRoute(LicensesRoute::class) || d.hasRoute(LicenseRoute::class) -> Tab.More
        else -> null
    }
}

private fun NavDestination.isTabRoot(entry: NavBackStackEntry): Boolean =
    hasRoute(PhotosRoute::class) || hasRoute(SharesRoute::class) || hasRoute(MoreRoute::class) || hasRoute(SharedWithMeRoute::class) ||
        (hasRoute(FolderRoute::class) && entry.toRoute<FolderRoute>().folderId == null)

/** The signed-in app: bottom bar + navigation host + snackbar. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MainShell(graph: AppGraph) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val lockEnabled by graph.settings.appLock.collectAsState(initial = true)
    val locked by AppLock.locked.collectAsState()
    val localNetwork = rememberLocalNetworkAccess(visible = !(lockEnabled && locked)) // Never above the lock screen.
    val nav = remember(navController) { AppNavigator(navController, graph, context, scope, snackbar) }
    val pendingUploads by graph.db.uploads().observePendingCount().collectAsState(initial = 0)
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val peopleSharing = serverState.has(Feature.PEOPLE_SHARING)

    // Refresh capabilities and identity at start-up and whenever the app comes to the foreground.
    // The update check runs after the refresh, so it sees current capabilities (throttled).
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        scope.launch {
            // Paired before Android 17 arrived, or the server moved to the local network.
            val url = graph.sessions.current?.baseUrl
            if (url != null && !LocalNetwork.isDeclined(context) && LocalNetwork.isMissingFor(context, url)) {
                if (!localNetwork.ensure(url)) LocalNetwork.setDeclined(context)
            }
            runCatching { graph.server.refresh() }
            graph.updates.checkIfDue()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { graph.updates.resumeAfterPermission() }
    LaunchedEffect(Unit) {
        graph.server.loadCached()
        graph.uploads.kick()
        graph.offline.ensureScheduled()
        graph.cameraBackup.reschedule(keepRun = true)
        graph.updates.schedule()
    }
    // "Update available" and other updater notifications open the settings.
    val openUpdates by graph.updates.openSettings.collectAsStateWithLifecycle()
    LaunchedEffect(openUpdates) {
        if (openUpdates) {
            graph.updates.settingsOpened()
            nav.navigateTop(SettingsRoute)
        }
    }

    // Shares and quick sign-in links that arrived through the activity.
    val pendingShare by graph.pendingShare.collectAsStateWithLifecycle()
    LaunchedEffect(pendingShare) {
        if (pendingShare.isNotEmpty()) nav.navigate(ShareReceiveRoute)
    }
    val pendingLink by graph.pendingLink.collectAsStateWithLifecycle()
    LaunchedEffect(pendingLink) {
        val link = pendingLink ?: return@LaunchedEffect
        graph.pendingLink.value = null
        val secret = loginSecretOf(link, graph.sessions.current?.baseUrl)
        when {
            secret != null -> nav.navigate(LoginApproveRoute(secret))
            dev.tidebox.app.ui.onboarding.isPairScheme(link.scheme) -> nav.showMessage(contextRes.getString(R.string.already_paired))
            else -> nav.showMessage(contextRes.getString(R.string.link_other_server))
        }
    }

    // Shared photo transitions only while the viewer is opening, shown or closing.
    val mediaGate = remember { SharedMediaGate() }
    DisposableEffect(navController) {
        // Synchronous, so the gate is open before the opening transition starts.
        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
            if (destination.hasRoute(ImageViewerRoute::class)) mediaGate.viewerInvolved = true
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    val visibleEntries by navController.visibleEntries.collectAsState()
    LaunchedEffect(visibleEntries) {
        mediaGate.viewerInvolved = visibleEntries.any { it.destination.hasRoute(ImageViewerRoute::class) }
    }

    val backStack by navController.currentBackStackEntryAsState()
    // Back on the very first screen (Files root): handled here so that Android does not play
    // its predictive "back to home" animation (the whole window shrinking into a card), which
    // looks out of place here. The app simply goes to the background, as a root Back normally does.
    val rootContext = LocalContext.current
    BackHandler(enabled = backStack != null && navController.previousBackStackEntry == null) {
        rootContext.findFragmentActivity()?.moveTaskToBack(true)
    }
    LaunchedEffect(backStack) {
        backStack?.let { entry -> tabOf(entry)?.let { nav.tab = it } }
    }
    val fullScreen = backStack?.destination?.isFullScreen() == true
    val showBar = !fullScreen && !nav.selectionActive

    // Motion of the navigation host: a plain horizontal slide (Back, and the predictive back
    // gesture that drives it, play the same slide in reverse), a quick cross-fade between
    // tabs, the shared photo for the viewer. Nothing at all with "Remove animations".
    val reduceMotion = LocalReduceMotion.current
    val slide: FiniteAnimationSpec<IntOffset> = tween(NAV_SLIDE_MS, easing = FastOutSlowInEasing)
    val tabFade: FiniteAnimationSpec<Float> = tween(TAB_FADE_MS)
    val viewerFade: FiniteAnimationSpec<Float> = tween(VIEWER_FADE_MS)
    val slowEffects: FiniteAnimationSpec<Float> = MaterialTheme.motionScheme.slowEffectsSpec()
    val effects: FiniteAnimationSpec<Float> = MaterialTheme.motionScheme.defaultEffectsSpec()

    fun AnimatedContentTransitionScope<NavBackStackEntry>.tabSwitch(): Boolean =
        (initialState.destination.isTabRoot(initialState) && targetState.destination.isTabRoot(targetState)) ||
            nav.isTabSwitch(initialState.id, targetState.id)
    fun AnimatedContentTransitionScope<NavBackStackEntry>.toViewer(): Boolean =
        targetState.destination.hasRoute(ImageViewerRoute::class)
    fun AnimatedContentTransitionScope<NavBackStackEntry>.fromViewer(): Boolean =
        initialState.destination.hasRoute(ImageViewerRoute::class)

    SharedTransitionLayout(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this, LocalSharedMediaGate provides mediaGate) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    AnimatedVisibility(
                        visible = showBar,
                        enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } + fadeIn(effects),
                        exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it } + fadeOut(effects),
                    ) {
                        CloudNavBar(selected = nav.tab, moreBadge = pendingUploads, peopleSharing = peopleSharing, onSelect = nav::selectTab)
                    }
                },
                contentWindowInsets = WindowInsets(0),
            ) { inner ->
                Column(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
                    // The banner pads itself below the status bar; when it shows, the screens below
                    // must not add the status bar inset a second time.
                    var bannerShown by remember { mutableStateOf(false) }
                    var loginBannerShown by remember { mutableStateOf(false) }
                    Column(Modifier.onSizeChanged { bannerShown = it.height > 0 }) {
                        Box(Modifier.onSizeChanged { loginBannerShown = it.height > 0 }) {
                            LoginRequestsBanner(nav)
                        }
                        // Below the sign-in banner, it must not pad for the status bar again.
                        Box(if (loginBannerShown) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier) {
                            UpdateBanner(nav)
                        }
                    }
                    val hostModifier = if (bannerShown && !fullScreen) {
                        Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)
                    } else {
                        Modifier.weight(1f)
                    }
                    NavHost(
                        navController,
                        startDestination = FolderRoute(null),
                        modifier = hostModifier,
                        enterTransition = {
                            when {
                                reduceMotion -> EnterTransition.None
                                toViewer() -> fadeIn(slowEffects)
                                tabSwitch() -> fadeIn(tabFade)
                                else -> slideInHorizontally(slide) { it }
                            }
                        },
                        exitTransition = {
                            when {
                                reduceMotion -> ExitTransition.None
                                toViewer() -> fadeOut(slowEffects, targetAlpha = 0.999f)
                                tabSwitch() -> fadeOut(tabFade)
                                else -> slideOutHorizontally(slide) { -it / 4 }
                            }
                        },
                        // Back: the reverse slide, also followed step by step by the predictive back gesture.
                        popEnterTransition = {
                            when {
                                reduceMotion -> EnterTransition.None
                                fromViewer() -> EnterTransition.None
                                tabSwitch() -> fadeIn(tabFade)
                                else -> slideInHorizontally(slide) { -it / 4 }
                            }
                        },
                        popExitTransition = {
                            when {
                                reduceMotion -> ExitTransition.None
                                // The photo flies back into its thumbnail (shared element) while the black
                                // viewer fades: both follow the back gesture, nothing scales or slides.
                                fromViewer() -> fadeOut(viewerFade)
                                tabSwitch() -> fadeOut(tabFade)
                                else -> slideOutHorizontally(slide) { it }
                            }
                        },
                    ) {
                        composable<FolderRoute> { Dest(this) { BrowserScreen(nav, it.toRoute<FolderRoute>().folderId) } }
                        composable<SharedFolderRoute> { Dest(this) { BrowserScreen(nav, it.toRoute<SharedFolderRoute>().folderId) } }
                        composable<PhotosRoute> { Dest(this) { PhotosScreen(nav) } }
                        composable<AlbumRoute> {
                            val r = it.toRoute<AlbumRoute>()
                            Dest(this) { AlbumScreen(nav, r.albumId, r.name) }
                        }
                        composable<AutoAlbumRoute> {
                            val r = it.toRoute<AutoAlbumRoute>()
                            Dest(this) { AutoAlbumScreen(nav, r.key, r.title) }
                        }
                        composable<PersonRoute> {
                            val r = it.toRoute<PersonRoute>()
                            Dest(this) { PersonScreen(nav, r.personId, r.name) }
                        }
                        composable<BurstsRoute> { Dest(this) { BurstCleanupScreen(nav) } }
                        composable<MoreRoute> { Dest(this) { MoreScreen(nav, pendingUploads) } }
                        composable<RecentRoute> { Dest(this) { RecentScreen(nav) } }
                        composable<StarredRoute> { Dest(this) { StarredScreen(nav) } }
                        composable<OfflineRoute> { Dest(this) { OfflineScreen(nav) } }
                        composable<TrashRoute> { Dest(this) { TrashScreen(nav) } }
                        composable<SearchRoute> { Dest(this) { SearchScreen(nav) } }
                        composable<SharesRoute> { Dest(this) { SharesScreen(nav) } }
                        composable<SharedWithMeRoute> { Dest(this) { SharedWithMeScreen(nav) } }
                        composable<DetailsRoute> { Dest(this) { DetailsScreen(nav, it.toRoute<DetailsRoute>().fileId) } }
                        composable<FileSharesRoute> { Dest(this) { FileSharesScreen(nav, it.toRoute<FileSharesRoute>().fileId) } }
                        composable<ImageViewerRoute> { Dest(this) { ImageViewerScreen(nav, it.toRoute<ImageViewerRoute>().fileId) } }
                        composable<PlayerRoute> { Dest(this) { PlayerScreen(nav, it.toRoute<PlayerRoute>().fileId) } }
                        composable<PdfRoute> { Dest(this) { PdfScreen(nav, it.toRoute<PdfRoute>().fileId) } }
                        composable<UploadsRoute> { Dest(this) { UploadsScreen(nav) } }
                        composable<ShareReceiveRoute> { Dest(this) { ShareReceiveScreen(nav) } }
                        composable<LoginRequestsRoute> { Dest(this) { LoginRequestsScreen(nav) } }
                        composable<LoginApproveRoute> {
                            val r = it.toRoute<LoginApproveRoute>()
                            Dest(this) { LoginApproveScreen(nav, r.secret, r.scanned) }
                        }
                        composable<ScanLoginRoute> { Dest(this) { ScanLoginScreen(nav) } }
                        composable<SettingsRoute> { Dest(this) { SettingsScreen(nav) } }
                        composable<BackupSettingsRoute> { Dest(this) { BackupSettingsScreen(nav) } }
                        composable<LicensesRoute> { Dest(this) { LicensesScreen(nav) } }
                        composable<LicenseRoute> {
                            val r = it.toRoute<LicenseRoute>()
                            Dest(this) { LicenseScreen(nav, r.index) }
                        }
                    }
                }
                nav.opener.Host()
            }
        }
    }
}

/** Provides the destination's animated scope to the shared photo transitions. */
@Composable
private fun Dest(scope: androidx.compose.animation.AnimatedVisibilityScope, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalNavAnimatedScope provides scope, content = content)
}

private data class TabSpec(val tab: Tab, val label: Int, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabSpecs = listOf(
    TabSpec(Tab.Files, R.string.nav_files, Icons.Outlined.Folder, Icons.Filled.Folder),
    TabSpec(Tab.SharedWithMe, R.string.nav_shared_with_me_tab, Icons.Outlined.FolderShared, Icons.Filled.FolderShared),
    TabSpec(Tab.Photos, R.string.nav_photos, Icons.Outlined.PhotoLibrary, Icons.Filled.PhotoLibrary),
    TabSpec(Tab.Shares, R.string.nav_shared_tab, Icons.Outlined.Link, Icons.Filled.Link),
    TabSpec(Tab.More, R.string.nav_more, Icons.Outlined.Apps, Icons.Filled.Apps),
)

/** The bottom bar: the selected tab's icon swaps to filled and gives a small spring bounce. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CloudNavBar(selected: Tab, moreBadge: Int, peopleSharing: Boolean, onSelect: (Tab) -> Unit) {
    val haptics = rememberHaptics()
    ShortNavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        // "Shared with me" only when the server offers it; next to it the links
        // tab is called "Links", so the two are not both "Shared".
        val specs = if (peopleSharing) {
            tabSpecs.map { if (it.tab == Tab.Shares) it.copy(label = R.string.nav_links_tab) else it }
        } else {
            tabSpecs.filter { it.tab != Tab.SharedWithMe }
        }
        specs.forEach { spec ->
            val isSelected = spec.tab == selected
            val bounce by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0f,
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "tab-bounce",
            )
            ShortNavigationBarItem(
                selected = isSelected,
                onClick = {
                    if (!isSelected) haptics.tick()
                    onSelect(spec.tab)
                },
                icon = {
                    val icon = if (isSelected) spec.selectedIcon else spec.icon
                    val iconModifier = Modifier.graphicsLayer {
                        val s = 1f + 0.12f * bounce * (1f - bounce) * 4f
                        scaleX = s
                        scaleY = s
                    }
                    if (spec.tab == Tab.More && moreBadge > 0) {
                        BadgedBox(badge = { Badge { Text(moreBadge.toString()) } }) { Icon(icon, null, iconModifier) }
                    } else {
                        Icon(icon, null, iconModifier)
                    }
                },
                label = { Text(stringResource(spec.label)) },
            )
        }
    }
}

/**
 * The secret of a quick sign-in URL `<base url>/q/<secret>` of the paired
 * server, or null when the link is something else or for another server.
 */
fun loginSecretOf(link: android.net.Uri, baseUrl: String?): String? {
    if (baseUrl == null) return null
    val url = link.toString()
    val base = baseUrl.trimEnd('/')
    val prefix = "$base/q/"
    val matches = url.startsWith(prefix) ||
        // The QR may carry a host name in another case; compare host case-insensitively.
        run {
            val b = android.net.Uri.parse(base)
            link.scheme.equals(b.scheme, true) && link.host.equals(b.host, true) &&
                link.port == b.port && (link.path ?: "").startsWith((b.path ?: "").trimEnd('/') + "/q/")
        }
    if (!matches) return null
    val secret = link.lastPathSegment ?: return null
    return secret.takeIf { it.length in 20..128 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
}

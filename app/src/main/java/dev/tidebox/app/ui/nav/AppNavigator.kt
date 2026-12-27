package dev.tidebox.app.ui.nav

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import dev.tidebox.app.AppGraph
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.ui.viewer.FileOpener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The destinations of the bottom bar ("Shared with me" only with people_sharing). */
enum class Tab(val route: Any) {
    Files(FolderRoute(null)),
    SharedWithMe(SharedWithMeRoute),
    Photos(PhotosRoute),
    Shares(SharesRoute),
    More(MoreRoute),
}

/**
 * What every screen of the signed-in app gets: navigation, the bottom bar,
 * the snackbar and the dependency graph.
 */
class AppNavigator(
    val navController: NavHostController,
    val graph: AppGraph,
    val context: Context,
    val scope: CoroutineScope,
    val snackbar: SnackbarHostState,
) {
    /** Opens files by type (viewers, player, PDF, other apps). */
    val opener = FileOpener(this)

    /** The tab shown as selected in the bottom bar. */
    var tab by mutableStateOf(Tab.Files)
        internal set

    /** A screen is in selection mode: its floating toolbar replaces the bottom bar. */
    var selectionActive by mutableStateOf(false)
        private set

    /** Lets a screen hide the bottom bar while [active] (selection mode). */
    @Composable
    fun ReportSelection(active: Boolean) {
        DisposableEffect(active) {
            if (active) selectionActive = true
            onDispose { if (active) selectionActive = false }
        }
    }

    fun back() {
        // Never pop the last entry (a quick double tap on Back would leave an
        // empty, blank navigation host): fall back to the Files tab instead.
        if (navController.previousBackStackEntry == null || !navController.popBackStack()) selectTab(Tab.Files)
    }

    fun navigate(route: Any) {
        navController.navigate(route) { launchSingleTop = true }
    }

    /**
     * Switches tab keeping each tab's own back stack (the folder you were in
     * stays open). Selecting the current tab again returns to its first screen.
     */
    fun selectTab(target: Tab) {
        if (target == tab && navController.currentBackStackEntry != null) {
            if (!navController.popBackStack(target.route, inclusive = false)) navigateTab(target)
            return
        }
        navigateTab(target)
    }

    private fun navigateTab(target: Tab) {
        tab = target
        val from = navController.currentBackStackEntry?.id
        navController.navigate(target.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        lastTabSwitch = from to navController.currentBackStackEntry?.id
    }

    /** The (from, to) back stack entry ids of the last tab switch: it cross-fades instead of sliding. */
    private var lastTabSwitch: Pair<String?, String?> = null to null

    /** True when going from entry [fromId] to [toId] is the last bottom bar tab switch. */
    fun isTabSwitch(fromId: String, toId: String): Boolean =
        lastTabSwitch.first == fromId && lastTabSwitch.second == toId

    /** Opens a screen of the "More" tab (settings, uploads...) from anywhere. */
    fun navigateTop(route: Any) {
        if (route == FolderRoute(null)) {
            selectTab(Tab.Files)
            return
        }
        navigateTab(Tab.More)
        if (route != MoreRoute) navigate(route)
    }

    /**
     * Pushes a folder as a new back stack entry. (Not `launchSingleTop`: with it,
     * Navigation would reuse the current folder entry and only swap its
     * arguments, so Back would not return to the parent folder.)
     */
    fun openFolder(folderId: String?) = navController.navigate(FolderRoute(folderId))

    /** Pushes a folder; one shared by another account gets its own destination ([SharedFolderRoute]). */
    fun openFolder(item: FileItem) =
        navController.navigate(if (item.isShared) SharedFolderRoute(item.id) else FolderRoute(item.id))

    fun openFile(item: FileItem, siblings: List<FileItem> = emptyList()) {
        if (item.isFolder) openFolder(item) else opener.open(item, siblings)
    }

    fun showMessage(text: String, long: Boolean = false) {
        scope.launch {
            snackbar.showSnackbar(text, withDismissAction = long, duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short)
        }
    }

    fun showError(error: Throwable) = showMessage(error.userMessage(context), long = true)

    /** A message with an action button; [onAction] runs when it is pressed. */
    fun showMessage(text: String, action: String, onAction: () -> Unit) {
        scope.launch {
            if (snackbar.showSnackbar(text, actionLabel = action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onAction()
        }
    }

    fun string(id: Int, vararg args: Any): String = context.getString(id, *args)
}

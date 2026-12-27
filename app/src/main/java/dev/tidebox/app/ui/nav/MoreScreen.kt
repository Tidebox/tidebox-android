package dev.tidebox.app.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.StorageInfo
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.GroupRow
import dev.tidebox.app.ui.design.ListGroup
import dev.tidebox.app.ui.design.rememberCollapsingBar
import kotlinx.coroutines.CancellationException

/** The "More" tab: account, storage and every other section of the app. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MoreScreen(nav: AppNavigator, pendingUploads: Int) {
    val graph = nav.graph
    val context = LocalContext.current
    val session by graph.sessions.session.collectAsStateWithLifecycle()
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    var storage by remember { mutableStateOf<StorageInfo?>(null) }
    LaunchedEffect(serverState.has(Feature.FILES)) {
        if (!serverState.has(Feature.FILES)) return@LaunchedEffect
        storage = try {
            apiCall { graph.api().storage() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    val bar = rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = { CollapsingTopBar(stringResource(R.string.nav_more), bar) },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        ) {
            // Account card: who is signed in, where, and how full the space is.
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val initial = (session?.userName?.firstOrNull() ?: session?.userEmail?.firstOrNull() ?: 'C').uppercaseChar()
                    Box(
                        Modifier.size(56.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(initial.toString(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            session?.userName?.ifBlank { null } ?: session?.userEmail ?: "",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(session?.userEmail?.takeIf { session?.userName?.isNotBlank() == true }, session?.serverName)
                                .joinToString("\n"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        )
                    }
                }
                storage?.let { s ->
                    val total = if (s.quota > 0) s.quota else (s.used + (s.diskFree ?: 0)).takeIf { it > 0 }
                    if (total != null) {
                        val fraction = (s.used.toFloat() / total).coerceIn(0f, 1f)
                        LinearWavyProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f),
                        )
                        Text(
                            stringResource(R.string.more_storage_used, Format.size(context, s.used), Format.size(context, total)),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            ListGroup(stringResource(R.string.more_library)) {
                GroupRow(stringResource(R.string.nav_recent), icon = Icons.Outlined.History, onClick = { nav.navigate(RecentRoute) })
                GroupRow(stringResource(R.string.nav_starred), icon = Icons.Outlined.StarOutline, onClick = { nav.navigate(StarredRoute) })
                GroupRow(
                    stringResource(R.string.nav_offline),
                    subtitle = stringResource(R.string.more_offline_hint),
                    icon = Icons.Outlined.OfflinePin,
                    onClick = { nav.navigate(OfflineRoute) },
                )
                GroupRow(stringResource(R.string.nav_trash), icon = Icons.Outlined.Delete, onClick = { nav.navigate(TrashRoute) })
            }
            ListGroup(stringResource(R.string.more_activity)) {
                GroupRow(
                    stringResource(R.string.nav_uploads),
                    icon = Icons.Outlined.CloudUpload,
                    trailing = if (pendingUploads > 0) {
                        { Badge { Text(pendingUploads.toString()) } }
                    } else null,
                    onClick = { nav.navigate(UploadsRoute) },
                )
                GroupRow(
                    stringResource(R.string.nav_login_requests),
                    subtitle = stringResource(R.string.more_login_hint),
                    icon = Icons.AutoMirrored.Outlined.Login,
                    onClick = { nav.navigate(LoginRequestsRoute) },
                )
            }
            ListGroup(null, Modifier.padding(top = 16.dp)) {
                GroupRow(stringResource(R.string.nav_settings), icon = Icons.Outlined.Settings, onClick = { nav.navigate(SettingsRoute) })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

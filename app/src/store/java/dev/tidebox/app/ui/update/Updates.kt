package dev.tidebox.app.ui.update

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.tidebox.app.R
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.settings.VersionCard

/** Nothing to announce: the store does. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun UpdateBanner(nav: AppNavigator) = Unit

/** Settings: the installed version, and where the next one comes from. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun UpdatesSection(nav: AppNavigator) {
    VersionCard(stringResource(R.string.updates_from_store))
}

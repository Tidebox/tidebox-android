package dev.tidebox.app.ui.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.tidebox.app.R
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.GroupRow
import dev.tidebox.app.ui.design.ListGroup
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.LicenseRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings > About > Open-source licenses: what the app is made with. */
@Composable
fun LicensesScreen(nav: AppNavigator) {
    LicenseScaffold(nav, stringResource(R.string.licenses_title), null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            ComponentGroup(nav, null, Component.Kind.APP)
            ComponentGroup(nav, R.string.licenses_libraries, Component.Kind.LIBRARY)
            ComponentGroup(nav, R.string.licenses_other, Component.Kind.OTHER)
        }
    }
}

@Composable
private fun ComponentGroup(nav: AppNavigator, @StringRes title: Int?, kind: Component.Kind) {
    ListGroup(title?.let { stringResource(it) }) {
        COMPONENTS.forEachIndexed { index, c ->
            if (c.kind == kind) {
                GroupRow(
                    title = c.name,
                    subtitle = "${c.by}\n${c.license}",
                    onClick = { nav.navigate(LicenseRoute(index)) },
                )
            }
        }
    }
}

/** The full license texts of one component. */
@Composable
fun LicenseScreen(nav: AppNavigator, index: Int) {
    val component = COMPONENTS.getOrNull(index) ?: return
    val context = LocalContext.current
    val paragraphs by produceState(emptyList<String>(), index) {
        value = withContext(Dispatchers.IO) { component.texts.flatMap { licenseParagraphs(context.licenseText(it)) } }
    }
    LicenseScaffold(nav, component.name, component.license) {
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp)) {
                items(paragraphs) {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp))
                }
            }
        }
    }
}

private fun Context.licenseText(file: String): String =
    assets.open("licenses/$file").bufferedReader().use { it.readText() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LicenseScaffold(nav: AppNavigator, title: String, subtitle: String?, content: @Composable () -> Unit) {
    val bar = rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            CollapsingTopBar(
                title = title,
                subtitle = subtitle,
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = nav::back) },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) { content() }
    }
}

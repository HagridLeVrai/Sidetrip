package io.github.hagridlevrai.sidetrip.ui.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.AppStatus
import io.github.hagridlevrai.sidetrip.data.Release
import io.github.hagridlevrai.sidetrip.data.Report
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.install.InstallState
import io.github.hagridlevrai.sidetrip.ui.AppIcon
import io.github.hagridlevrai.sidetrip.ui.BackButton
import io.github.hagridlevrai.sidetrip.ui.Glyph
import io.github.hagridlevrai.sidetrip.ui.IconAction
import io.github.hagridlevrai.sidetrip.ui.NoticeCard
import io.github.hagridlevrai.sidetrip.ui.SectionTitle
import io.github.hagridlevrai.sidetrip.ui.Tile
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.home.installErrorText
import io.github.hagridlevrai.sidetrip.ui.lightMarkdown
import io.github.hagridlevrai.sidetrip.ui.megabytes
import io.github.hagridlevrai.sidetrip.ui.reports.ReportLine
import io.github.hagridlevrai.sidetrip.ui.shortDate
import io.github.hagridlevrai.sidetrip.ui.sizeLabel
import io.github.hagridlevrai.sidetrip.ui.steadyShapes
import io.github.hagridlevrai.sidetrip.ui.tileColors
import io.github.hagridlevrai.sidetrip.ui.toInstantOrNull

data class AppScreenState(
    val app: StoreApp,
    val install: InstallState? = null,
    val reports: List<Report> = emptyList(),
    val checked: Set<String> = emptySet(),
)

sealed interface AppAction {
    data object Back : AppAction

    data class Install(val release: Release) : AppAction

    data object Cancel : AppAction

    data object Launch : AppAction

    data object Uninstall : AppAction

    data object SystemInfo : AppAction

    data object OpenSource : AppAction

    data object Report : AppAction

    data class OpenThread(val number: Int) : AppAction

    data class Check(val label: String, val done: Boolean) : AppAction
}

@Composable
fun AppScreen(state: AppScreenState, onAction: (AppAction) -> Unit, modifier: Modifier = Modifier) {
    val app = state.app
    val release = app.latest ?: app.current
    var versions by remember { mutableStateOf(false) }

    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { BackButton { onAction(AppAction.Back) } },
                actions = {
                    IconAction(R.drawable.ic_history, R.string.version_history, { versions = true })
                    MoreMenu(app, onAction)
                },
                colors = barColors(),
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item("header") { Header(app, release) }
            item("actions") { Actions(state, release, onAction, onVersions = { versions = true }) }
            if (release != null && release.changes.isNotEmpty()) {
                item("changes") {
                    SectionTitle(stringResource(R.string.section_changes), Modifier.padding(top = 8.dp))
                    Tile { Changes(release.changes) }
                }
            }
            val checks = release?.checks.orEmpty()
            if (checks.isNotEmpty()) {
                item("checks-title") {
                    SectionTitle(stringResource(R.string.section_checks), Modifier.padding(top = 8.dp)) {
                        Text(
                            stringResource(R.string.checks_done, checks.count { it in state.checked }, checks.size),
                            Modifier.padding(end = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(checks, key = { index, _ -> "check:$index" }) { index, label ->
                    CheckLine(label, label in state.checked, index, checks.size) { onAction(AppAction.Check(label, it)) }
                }
            }
            if (state.reports.isNotEmpty()) {
                item("reports-title") { SectionTitle(stringResource(R.string.reports), Modifier.padding(top = 8.dp)) }
                itemsIndexed(state.reports, key = { _, report -> "report:${report.number}" }) { index, report ->
                    ReportLine(report, app, index, state.reports.size, showApp = false) { onAction(AppAction.OpenThread(report.number)) }
                }
            }
        }
    }

    if (versions) {
        VersionsSheet(app, onDismiss = { versions = false }) {
            versions = false
            onAction(AppAction.Install(it))
        }
    }
}

@Composable
private fun Header(app: StoreApp, release: Release?) {
    Row(
        Modifier.padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        AppIcon(app, size = 80.dp)
        Column {
            Text(app.name, style = MaterialTheme.typography.headlineMedium)
            val line = when (val status = app.status) {
                is AppStatus.UpToDate -> stringResource(R.string.version_installed, status.installed.versionName)
                else -> release?.let { stringResource(R.string.version_available, it.versionName, megabytes(app.size(it))) }
            }
            if (line != null) {
                Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Actions(state: AppScreenState, release: Release?, onAction: (AppAction) -> Unit, onVersions: () -> Unit) {
    val app = state.app
    Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val install = state.install) {
            is InstallState.Downloading, InstallState.Installing, InstallState.Queued ->
                ProgressCard(install) { onAction(AppAction.Cancel) }
            else -> {
                if (install is InstallState.Failed) {
                    Text(
                        installErrorText(install.reason),
                        Modifier.padding(horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                BoxWithConstraints {
                    // The icons and the margins, then the two labels, which grow with the text size.
                    if (maxWidth >= 205.dp + 160.dp * LocalDensity.current.fontScale) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MainButton(app, release, onAction, onVersions, Modifier.weight(1f))
                            ReportButton(onAction)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MainButton(app, release, onAction, onVersions, Modifier.fillMaxWidth())
                            ReportButton(onAction, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        if (app.status is AppStatus.OtherSignature) {
            NoticeCard(
                stringResource(R.string.signature_text),
                stringResource(R.string.uninstall_old),
                { onAction(AppAction.Uninstall) },
                serious = true,
            )
        }
    }
}

@Composable
private fun ReportButton(onAction: (AppAction) -> Unit, modifier: Modifier = Modifier) {
    val height = ButtonDefaults.MediumContainerHeight
    FilledTonalButton(
        onClick = { onAction(AppAction.Report) },
        modifier = modifier.heightIn(height),
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = true),
    ) {
        Glyph(R.drawable.ic_feedback)
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        Text(stringResource(R.string.report), style = ButtonDefaults.textStyleFor(height), maxLines = 1)
    }
}

/** The main thing to do, and next to it the choice of another version. */
@Composable
private fun MainButton(
    app: StoreApp,
    release: Release?,
    onAction: (AppAction) -> Unit,
    onVersions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val height = SplitButtonDefaults.MediumContainerHeight
    val launch = app.status is AppStatus.UpToDate
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                onClick = { if (launch) onAction(AppAction.Launch) else release?.let { onAction(AppAction.Install(it)) } },
                enabled = if (launch) !app.isSidetrip else release != null && app.status !is AppStatus.OtherSignature,
                modifier = Modifier.heightIn(height).fillMaxWidth(),
                shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Glyph(if (!launch) R.drawable.ic_download else if (app.isSidetrip) R.drawable.ic_check else R.drawable.ic_open_in_new)
                Spacer(Modifier.width(8.dp))
                val label = when (app.status) {
                    is AppStatus.UpToDate -> if (app.isSidetrip) R.string.section_up_to_date else R.string.open
                    is AppStatus.Update -> R.string.update
                    else -> R.string.install
                }
                Text(stringResource(label), style = ButtonDefaults.textStyleFor(height), maxLines = 1)
            }
        },
        trailingButton = {
            SplitButtonDefaults.TrailingButton(
                onClick = onVersions,
                modifier = Modifier.heightIn(height),
                shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
                contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
            ) {
                Glyph(
                    R.drawable.ic_expand_more,
                    Modifier.size(SplitButtonDefaults.trailingButtonIconSizeFor(height)),
                    stringResource(R.string.choose_version),
                )
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun ProgressCard(install: InstallState?, onCancel: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceBright) {
        Row(Modifier.padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (install) {
                    is InstallState.Downloading -> {
                        Text(stringResource(R.string.downloaded_of, megabytes(install.done), megabytes(install.total)))
                        val label = stringResource(R.string.download_progress, (install.progress * 100).toInt())
                        LinearWavyProgressIndicator(
                            progress = { install.progress },
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                        )
                    }
                    else -> {
                        Text(stringResource(if (install == InstallState.Queued) R.string.queued else R.string.installing))
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            if (install == InstallState.Installing) {
                Spacer(Modifier.width(48.dp))
            } else {
                IconAction(R.drawable.ic_close, R.string.cancel_download, onCancel)
            }
        }
    }
}

@Composable
private fun Changes(changes: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        changes.forEach { change ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("•", style = MaterialTheme.typography.bodyLarge)
                Text(lightMarkdown(change), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun CheckLine(label: String, done: Boolean, index: Int, count: Int, onChange: (Boolean) -> Unit) {
    SegmentedListItem(
        checked = done,
        onCheckedChange = onChange,
        shapes = steadyShapes(index, count),
        // A checked line is finished work, not a selection: it keeps the colour of the others.
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
            selectedContainerColor = MaterialTheme.colorScheme.surfaceBright,
            selectedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        leadingContent = { Checkbox(done, null) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
    }
}

@Composable
private fun MoreMenu(app: StoreApp, onAction: (AppAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun pick(action: AppAction) {
        open = false
        onAction(action)
    }
    Box {
        IconAction(R.drawable.ic_more_vert, R.string.more, { open = true })
        DropdownMenu(open, { open = false }, containerColor = MaterialTheme.colorScheme.surfaceBright) {
            if (app.installed != null) {
                DropdownMenuItem({ Text(stringResource(R.string.open)) }, { pick(AppAction.Launch) }, leadingIcon = { Glyph(R.drawable.ic_open_in_new) })
                DropdownMenuItem({ Text(stringResource(R.string.system_info)) }, { pick(AppAction.SystemInfo) }, leadingIcon = { Glyph(R.drawable.ic_info) })
                DropdownMenuItem({ Text(stringResource(R.string.uninstall)) }, { pick(AppAction.Uninstall) }, leadingIcon = { Glyph(R.drawable.ic_delete) })
            }
            if (app.entry.manifest.source != null) {
                DropdownMenuItem({ Text(stringResource(R.string.source_code)) }, { pick(AppAction.OpenSource) }, leadingIcon = { Glyph(R.drawable.ic_code) })
            }
        }
    }
}

@Composable
private fun VersionsSheet(app: StoreApp, onDismiss: () -> Unit, onInstall: (Release) -> Unit) {
    var older by remember { mutableStateOf<Release?>(null) }
    val context = LocalContext.current
    val installed = app.installed?.versionCode
    val all = app.entry.manifest.releases.sortedByDescending { it.versionCode }
    ModalBottomSheet(onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item { SectionTitle(stringResource(R.string.version_history)) }
            itemsIndexed(all, key = { _, release -> release.versionCode }) { index, release ->
                val available = release in app.releases
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index, all.size),
                    colors = tileColors(),
                    verticalAlignment = Alignment.CenterVertically,
                    supportingContent = {
                        val date = shortDate(context, release.publishedAt?.toInstantOrNull())
                        Column {
                            Text(listOf(date, sizeLabel(app.size(release))).filter { it.isNotEmpty() }.joinToString(", "))
                            (release.summary ?: release.changes.firstOrNull())?.let {
                                Text(it.replaceFirstChar(Char::uppercase), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    },
                    trailingContent = {
                        when {
                            release.versionCode == installed -> Text(stringResource(R.string.installed))
                            !available -> Text(stringResource(R.string.removed))
                            else -> FilledTonalButton({
                                if (installed != null && release.versionCode < installed) older = release else onInstall(release)
                            }) { Text(stringResource(R.string.install)) }
                        }
                    },
                ) {
                    Text(release.versionName)
                }
            }
        }
    }
    older?.let { release ->
        AlertDialog(
            onDismissRequest = { older = null },
            title = { Text(stringResource(R.string.older_title, release.versionName)) },
            text = { Text(stringResource(R.string.older_text)) },
            confirmButton = {
                Button({
                    older = null
                    onInstall(release)
                }) { Text(stringResource(R.string.uninstall_and_install)) }
            },
            dismissButton = { TextButton({ older = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

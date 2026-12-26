package io.github.hagridlevrai.sidetrip.ui.reports

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.Report
import io.github.hagridlevrai.sidetrip.data.ReportStatus
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.data.SyncStatus
import io.github.hagridlevrai.sidetrip.ui.Badge
import io.github.hagridlevrai.sidetrip.ui.EmptyState
import io.github.hagridlevrai.sidetrip.ui.Glyph
import io.github.hagridlevrai.sidetrip.ui.MainBar
import io.github.hagridlevrai.sidetrip.ui.MainTab
import io.github.hagridlevrai.sidetrip.ui.ProblemCard
import io.github.hagridlevrai.sidetrip.ui.SectionTitle
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.shortDate
import io.github.hagridlevrai.sidetrip.ui.tileColors
import io.github.hagridlevrai.sidetrip.ui.toInstantOrNull

private enum class Group(@param:StringRes val title: Int, val statuses: Set<ReportStatus>) {
    MINE(R.string.group_mine, setOf(ReportStatus.QUESTION, ReportStatus.TO_VALIDATE)),
    CLAUDE(R.string.group_claude, setOf(ReportStatus.IN_PROGRESS, ReportStatus.SENT)),
    DONE(R.string.group_done, setOf(ReportStatus.DONE)),
}

@Composable
fun ReportsScreen(
    reports: List<Report>,
    apps: List<StoreApp>,
    sync: SyncStatus,
    onOpen: (Int) -> Unit,
    onReport: () -> Unit,
    onRefresh: () -> Unit,
    onFixProblem: () -> Unit,
    onTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.reports), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.headlineMedium)
                },
                colors = barColors(),
            )
        },
        bottomBar = { MainBar(MainTab.REPORTS, onTab, reports.count { it.waitsForMe }) },
        floatingActionButton = {
            SmallExtendedFloatingActionButton(onReport) {
                Glyph(R.drawable.ic_feedback)
                Text(stringResource(R.string.report), Modifier.padding(start = 12.dp))
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        PullToRefreshBox(sync.running, onRefresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                sync.problem?.let { problem ->
                    item("problem") { ProblemCard(problem, onFixProblem, Modifier.padding(bottom = 8.dp)) }
                }
                val groups = Group.entries.map { group -> group to reports.filter { it.status in group.statuses } }.filter { it.second.isNotEmpty() }
                groups.forEachIndexed { position, (group, lines) ->
                    item(group.name) { SectionTitle(stringResource(group.title), Modifier.padding(top = if (position == 0) 0.dp else 8.dp)) }
                    itemsIndexed(lines, key = { _, report -> report.number }) { index, report ->
                        ReportLine(report, apps.firstOrNull { it.id == report.appId }, index, lines.size) { onOpen(report.number) }
                    }
                }
                if (reports.isEmpty() && sync.problem == null) {
                    item("empty") {
                        EmptyState(R.drawable.ic_forum, stringResource(R.string.empty_reports_title), stringResource(R.string.empty_reports_text))
                    }
                }
            }
        }
    }
}

@Composable
fun ReportLine(report: Report, app: StoreApp?, index: Int, count: Int, showApp: Boolean = true, onClick: () -> Unit) {
    val context = LocalContext.current
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = tileColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { StatusBadge(report.status) },
        supportingContent = {
            val status = statusText(report, app)
            Text(
                if (showApp && app != null) stringResource(R.string.app_and_status, app.name, status) else status.replaceFirstChar(Char::uppercase),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Text(shortDate(context, report.updatedAt.toInstantOrNull()), style = MaterialTheme.typography.bodySmall)
        },
    ) {
        Text(report.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun statusText(report: Report, app: StoreApp?): String {
    val fixedIn = report.fixedIn?.let { code -> app?.entry?.manifest?.releases?.firstOrNull { it.versionCode == code }?.versionName }
    return when (report.status) {
        ReportStatus.SENT -> stringResource(R.string.status_sent)
        ReportStatus.IN_PROGRESS -> stringResource(R.string.status_in_progress)
        ReportStatus.QUESTION -> stringResource(R.string.status_question)
        ReportStatus.TO_VALIDATE ->
            if (fixedIn != null) stringResource(R.string.status_to_validate_in, fixedIn) else stringResource(R.string.status_to_validate)
        ReportStatus.DONE -> stringResource(R.string.status_done)
    }
}

@Composable
private fun StatusBadge(status: ReportStatus) {
    val colors = MaterialTheme.colorScheme
    when (status) {
        ReportStatus.IN_PROGRESS -> {
            val label = stringResource(R.string.status_in_progress)
            val stroke = with(LocalDensity.current) { Stroke(3.dp.toPx(), cap = StrokeCap.Round) }
            CircularWavyProgressIndicator(
                Modifier.size(40.dp).semantics { contentDescription = label },
                stroke = stroke,
                trackStroke = stroke,
                wavelength = WavyProgressIndicatorDefaults.CircularWavelength,
            )
        }
        ReportStatus.QUESTION -> Badge(R.drawable.ic_help, colors.tertiaryContainer, colors.onTertiaryContainer)
        ReportStatus.TO_VALIDATE -> Badge(R.drawable.ic_check, colors.tertiaryContainer, colors.onTertiaryContainer)
        ReportStatus.SENT -> Badge(R.drawable.ic_schedule, colors.secondaryContainer, colors.onSecondaryContainer)
        ReportStatus.DONE -> Badge(R.drawable.ic_check, colors.surfaceContainerHighest, colors.onSurfaceVariant)
    }
}

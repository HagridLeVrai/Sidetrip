package io.github.hagridlevrai.sidetrip.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.AppStatus
import io.github.hagridlevrai.sidetrip.data.Report
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.data.SyncStatus
import io.github.hagridlevrai.sidetrip.install.InstallError
import io.github.hagridlevrai.sidetrip.install.InstallState
import io.github.hagridlevrai.sidetrip.ui.AppIcon
import io.github.hagridlevrai.sidetrip.ui.EmptyState
import io.github.hagridlevrai.sidetrip.ui.Glyph
import io.github.hagridlevrai.sidetrip.ui.IconAction
import io.github.hagridlevrai.sidetrip.ui.MainBar
import io.github.hagridlevrai.sidetrip.ui.MainTab
import io.github.hagridlevrai.sidetrip.ui.NoticeCard
import io.github.hagridlevrai.sidetrip.ui.ProblemCard
import io.github.hagridlevrai.sidetrip.ui.SectionTitle
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.dateInSentence
import io.github.hagridlevrai.sidetrip.ui.lightMarkdown
import io.github.hagridlevrai.sidetrip.ui.megabytes
import io.github.hagridlevrai.sidetrip.ui.sizeLabel
import io.github.hagridlevrai.sidetrip.ui.tileColors
import java.time.Instant

data class HomeState(
    val apps: List<StoreApp> = emptyList(),
    val questions: List<Report> = emptyList(),
    val installs: Map<String, InstallState> = emptyMap(),
    val sync: SyncStatus = SyncStatus(),
    val canInstall: Boolean = true,
    val reportsWaiting: Int = 0,
)

sealed interface HomeAction {
    data class Open(val appId: String) : HomeAction

    data class Install(val app: StoreApp) : HomeAction

    data class Cancel(val appId: String) : HomeAction

    data class Launch(val appId: String) : HomeAction

    data class Answer(val number: Int, val text: String) : HomeAction

    data class OpenThread(val number: Int) : HomeAction

    data object InstallAll : HomeAction

    data object AllowInstalls : HomeAction

    data object Report : HomeAction

    data object Refresh : HomeAction

    data object FixProblem : HomeAction
}

@Composable
fun HomeScreen(state: HomeState, onAction: (HomeAction) -> Unit, onTab: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val searched = query?.trim().orEmpty()
    val shown = state.apps.filter { it.name.contains(searched, ignoreCase = true) }
    val toInstall = shown.filter { it.toInstall || it.id in state.installs }
    val upToDate = shown - toInstall.toSet()
    val questions = if (searched.isEmpty()) state.questions else emptyList()
    BackHandler(enabled = query != null) { query = null }

    Scaffold(
        modifier,
        topBar = { HomeBar(query, onQuery = { query = it }) },
        bottomBar = { MainBar(MainTab.APPS, onTab, state.reportsWaiting) },
        floatingActionButton = {
            SmallExtendedFloatingActionButton(onClick = { onAction(HomeAction.Report) }) {
                Glyph(R.drawable.ic_feedback)
                Text(stringResource(R.string.report), Modifier.padding(start = 12.dp))
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.sync.running,
            onRefresh = { onAction(HomeAction.Refresh) },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                state.sync.problem?.let { problem ->
                    item("problem") { ProblemCard(problem, { onAction(HomeAction.FixProblem) }, Modifier.padding(bottom = 8.dp)) }
                }
                if (!state.canInstall && toInstall.isNotEmpty()) {
                    item("permission") {
                        NoticeCard(
                            stringResource(R.string.allow_installs_text),
                            stringResource(R.string.allow),
                            { onAction(HomeAction.AllowInstalls) },
                            Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
                if (toInstall.isNotEmpty()) {
                    item("install-title") {
                        SectionTitle(stringResource(R.string.section_to_install)) {
                            if (toInstall.count { it.id !in state.installs } > 1) {
                                TextButton({ onAction(HomeAction.InstallAll) }) { Text(stringResource(R.string.install_all)) }
                            }
                        }
                    }
                    itemsIndexed(toInstall, key = { _, app -> "install:${app.id}" }) { index, app ->
                        InstallLine(app, state.installs[app.id], index, toInstall.size, onAction, Modifier.animateItem())
                    }
                }
                if (questions.isNotEmpty()) {
                    item("question-title") {
                        SectionTitle(stringResource(R.string.section_questions), Modifier.padding(top = if (toInstall.isEmpty()) 0.dp else 8.dp))
                    }
                    itemsIndexed(questions, key = { _, report -> "question:${report.number}" }) { _, report ->
                        QuestionCard(
                            report,
                            state.apps.firstOrNull { it.id == report.appId },
                            onAction,
                            Modifier.padding(bottom = 6.dp).animateItem(),
                        )
                    }
                }
                if (upToDate.isNotEmpty()) {
                    item("current-title") {
                        val first = toInstall.isEmpty() && questions.isEmpty()
                        SectionTitle(stringResource(R.string.section_up_to_date), Modifier.padding(top = if (first) 0.dp else 8.dp))
                    }
                    itemsIndexed(upToDate, key = { _, app -> "current:${app.id}" }) { index, app ->
                        CurrentLine(app, index, upToDate.size, onAction, Modifier.animateItem())
                    }
                }
                if (shown.isEmpty() && state.apps.isNotEmpty()) {
                    item("not-found") {
                        EmptyState(R.drawable.ic_search, stringResource(R.string.not_found_title), stringResource(R.string.not_found_text, searched))
                    }
                }
                if (state.apps.isEmpty() && state.sync.problem == null && state.sync.lastSuccess != null) {
                    item("empty") {
                        EmptyState(R.drawable.ic_inbox, stringResource(R.string.empty_apps_title), stringResource(R.string.empty_apps_text))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeBar(query: String?, onQuery: (String?) -> Unit) {
    val focus = remember { FocusRequester() }
    TopAppBar(
        title = {
            if (query == null) {
                Text(stringResource(R.string.apps), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.headlineMedium)
            } else {
                TextField(
                    value = query,
                    onValueChange = onQuery,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    placeholder = { Text(stringResource(R.string.search_app)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        },
        actions = {
            if (query == null) {
                IconAction(R.drawable.ic_search, R.string.search, { onQuery("") })
            } else {
                IconAction(R.drawable.ic_close, R.string.close_search, { onQuery(null) })
            }
        },
        colors = barColors(),
    )
}

@Composable
private fun InstallLine(
    app: StoreApp,
    install: InstallState?,
    index: Int,
    count: Int,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val release = app.latest
    SegmentedListItem(
        onClick = { onAction(HomeAction.Open(app.id)) },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        modifier = modifier,
        colors = tileColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { AppIcon(app) },
        supportingContent = {
            when (install) {
                is InstallState.Downloading -> Column {
                    Text(stringResource(R.string.downloaded_of, megabytes(install.done), megabytes(install.total)))
                    val label = stringResource(R.string.download_progress, (install.progress * 100).toInt())
                    LinearWavyProgressIndicator(
                        progress = { install.progress },
                        modifier = Modifier.padding(top = 4.dp).fillMaxWidth().semantics { contentDescription = label },
                    )
                }
                InstallState.Installing -> Column {
                    Text(stringResource(R.string.installing))
                    LinearWavyProgressIndicator(Modifier.padding(top = 4.dp).fillMaxWidth())
                }
                InstallState.Queued -> Text(stringResource(R.string.queued))
                is InstallState.Failed -> Text(installErrorText(install.reason), color = MaterialTheme.colorScheme.error)
                null -> Text(
                    listOfNotNull(release?.versionName, release?.summary ?: release?.let { sizeLabel(app.size(it)) }).joinToString(", "),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = {
            when (install) {
                is InstallState.Downloading, InstallState.Queued ->
                    IconAction(R.drawable.ic_close, R.string.cancel_download, { onAction(HomeAction.Cancel(app.id)) })
                InstallState.Installing -> Spacer(Modifier.height(48.dp))
                is InstallState.Failed -> FilledTonalButton({ onAction(HomeAction.Install(app)) }) { Text(stringResource(R.string.retry)) }
                null -> Button({ onAction(HomeAction.Install(app)) }) { Text(stringResource(R.string.install)) }
            }
        },
    ) {
        Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CurrentLine(app: StoreApp, index: Int, count: Int, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    val installed = (app.status as? AppStatus.UpToDate)?.installed
    val since = installed?.updatedAt?.let { dateInSentence(LocalContext.current, Instant.ofEpochMilli(it)) }
    SegmentedListItem(
        onClick = { onAction(HomeAction.Open(app.id)) },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        modifier = modifier,
        colors = tileColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { AppIcon(app) },
        supportingContent = {
            val version = installed?.versionName.orEmpty()
            Text(if (since == null) version else stringResource(R.string.installed_since, version, since))
        },
        trailingContent = if (app.isSidetrip) {
            null
        } else {
            { FilledTonalButton({ onAction(HomeAction.Launch(app.id)) }) { Text(stringResource(R.string.open)) } }
        },
    ) {
        Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionCard(report: Report, app: StoreApp?, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    val question = report.question
    Surface(
        onClick = { onAction(HomeAction.OpenThread(report.number)) },
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                AppIcon(app)
                Column(Modifier.weight(1f)) {
                    Text(app?.name ?: report.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        lightMarkdown(question?.text ?: report.title),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FlowRow(Modifier.padding(start = 64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                question?.choices.orEmpty().take(3).forEach { choice ->
                    AnswerChip(choice) { onAction(HomeAction.Answer(report.number, choice)) }
                }
                // With ready answers, touching the card opens the thread to write another one.
                if (question?.choices.isNullOrEmpty()) {
                    AnswerChip(stringResource(R.string.answer)) { onAction(HomeAction.OpenThread(report.number)) }
                }
            }
        }
    }
}

@Composable
fun AnswerChip(text: String, onClick: () -> Unit) {
    SuggestionChip(
        onClick = onClick,
        label = { Text(text) },
        colors = SuggestionChipDefaults.suggestionChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
            labelColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = null,
    )
}

@Composable
fun installErrorText(error: InstallError): String = stringResource(
    when (error) {
        InstallError.OFFLINE -> R.string.error_offline
        InstallError.NO_ACCESS -> R.string.error_access
        InstallError.CORRUPTED -> R.string.error_corrupted
        InstallError.OTHER_SIGNATURE -> R.string.error_signature
        InstallError.OLDER -> R.string.error_older
        InstallError.NO_SPACE -> R.string.error_space
        InstallError.BLOCKED -> R.string.error_blocked
        InstallError.INCOMPATIBLE -> R.string.error_incompatible
        InstallError.UNKNOWN -> R.string.error_unknown
    },
)

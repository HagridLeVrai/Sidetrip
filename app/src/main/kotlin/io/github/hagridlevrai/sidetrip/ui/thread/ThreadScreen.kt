package io.github.hagridlevrai.sidetrip.ui.thread

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.Author
import io.github.hagridlevrai.sidetrip.data.Message
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.Report
import io.github.hagridlevrai.sidetrip.data.ReportStatus
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.install.InstallState
import io.github.hagridlevrai.sidetrip.ui.AppIcon
import io.github.hagridlevrai.sidetrip.ui.BackButton
import io.github.hagridlevrai.sidetrip.ui.Glyph
import io.github.hagridlevrai.sidetrip.ui.IconAction
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.home.AnswerChip
import io.github.hagridlevrai.sidetrip.ui.lightMarkdown
import io.github.hagridlevrai.sidetrip.ui.reports.statusText
import io.github.hagridlevrai.sidetrip.ui.shortDate
import io.github.hagridlevrai.sidetrip.ui.sizeLabel
import io.github.hagridlevrai.sidetrip.ui.toInstantOrNull

data class ThreadState(
    val report: Report,
    val app: StoreApp? = null,
    val install: InstallState? = null,
    val draft: String = "",
    val attached: ImageBitmap? = null,
    val sending: Boolean = false,
    val problem: Problem? = null,
)

sealed interface ThreadAction {
    data object Back : ThreadAction

    data class Draft(val text: String) : ThreadAction

    data object Attach : ThreadAction

    data object Detach : ThreadAction

    data object Dictate : ThreadAction

    data object Send : ThreadAction

    data class Answer(val text: String) : ThreadAction

    data object Fixed : ThreadAction

    data object StillBroken : ThreadAction

    data class Install(val versionCode: Long) : ThreadAction

    data object Relaunch : ThreadAction

    data object Close : ThreadAction

    data object Reopen : ThreadAction

    data object OpenOnGitHub : ThreadAction
}

private val BubbleWidth = 304.dp
private val Large = 20.dp
private val Small = 4.dp

/** @param capture loads a picture of the thread, or null while it is on its way. */
@Composable
fun ThreadScreen(
    state: ThreadState,
    onAction: (ThreadAction) -> Unit,
    capture: @Composable (String) -> ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val report = state.report
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(report.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val status = statusText(report, state.app)
                        Text(
                            state.app?.let { stringResource(R.string.app_and_status, it.name, status) } ?: status.replaceFirstChar(Char::uppercase),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { BackButton { onAction(ThreadAction.Back) } },
                actions = { MoreMenu(report, onAction) },
                colors = barColors(),
            )
        },
        bottomBar = { Composer(state, onAction) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        val messages = report.messages
        val list = rememberLazyListState(initialFirstVisibleItemIndex = (messages.size - 1).coerceAtLeast(0))
        LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1) }
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(messages, key = { it.id }) { message ->
                MessageGroup(message, state, onAction, capture)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageGroup(
    message: Message,
    state: ThreadState,
    onAction: (ThreadAction) -> Unit,
    capture: @Composable (String) -> ImageBitmap?,
) {
    val mine = message.author == Author.TESTER
    val colors = MaterialTheme.colorScheme
    val release = message.release?.let { code -> state.app?.releases?.firstOrNull { it.versionCode == code } }
    // Blocks of one message are glued together: the corners between them are small.
    val blocks = message.captures.size + (if (message.text.isEmpty()) 0 else 1) + (if (release == null) 0 else 1)
    var position = 0
    fun nextShape(): Shape {
        val first = position == 0
        val last = position == blocks - 1
        position++
        val top = if (first) Large else Small
        val bottom = if (last) Large else Small
        return if (mine) RoundedCornerShape(Large, top, bottom, Large) else RoundedCornerShape(top, Large, Large, bottom)
    }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.padding(horizontal = 12.dp).padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val name = when (message.author) {
                Author.TESTER -> stringResource(R.string.you)
                Author.CLAUDE -> stringResource(R.string.claude)
                Author.OTHER -> message.name.orEmpty()
            }
            Text(name, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(
                shortDate(LocalContext.current, message.at.toInstantOrNull()),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Normal,
                color = colors.onSurfaceVariant,
            )
        }
        message.captures.forEach { path -> Picture(capture(path), nextShape()) }
        if (message.text.isNotEmpty()) {
            Surface(
                shape = nextShape(),
                color = if (mine) colors.primaryContainer else colors.surfaceBright,
                contentColor = if (mine) colors.onPrimaryContainer else colors.onSurface,
                modifier = Modifier.widthIn(max = BubbleWidth),
            ) {
                Text(lightMarkdown(message.text), Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        if (release != null && state.app != null) {
            Surface(shape = nextShape(), color = colors.surfaceBright, modifier = Modifier.width(BubbleWidth)) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppIcon(state.app, size = 40.dp)
                    Column(Modifier.weight(1f)) {
                        Text("${state.app.name} ${release.versionName}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            sizeLabel(state.app.size(release)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    val installed = state.app.installed?.versionCode
                    when {
                        state.install != null && state.install !is InstallState.Failed ->
                            CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 3.dp)
                        installed != null && installed >= release.versionCode ->
                            Text(stringResource(R.string.installed), Modifier.padding(end = 4.dp), style = MaterialTheme.typography.labelLarge)
                        else -> FilledTonalButton({ onAction(ThreadAction.Install(release.versionCode)) }) {
                            Text(stringResource(R.string.install))
                        }
                    }
                }
            }
        }
        if (message == state.report.question && message.choices.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                message.choices.forEach { choice -> AnswerChip(choice) { onAction(ThreadAction.Answer(choice)) } }
            }
        }
    }
}

@Composable
private fun Picture(bitmap: ImageBitmap?, shape: Shape) {
    var zoomed by remember { mutableStateOf(false) }
    if (bitmap == null) {
        Box(
            Modifier.size(260.dp, 146.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
        return
    }
    Image(
        bitmap,
        stringResource(R.string.capture),
        Modifier
            .widthIn(max = 260.dp)
            .heightIn(max = 280.dp)
            .clip(shape)
            .clickable(onClickLabel = stringResource(R.string.enlarge)) { zoomed = true },
        contentScale = ContentScale.Fit,
    )
    if (zoomed) FullScreenPicture(bitmap) { zoomed = false }
}

@Composable
private fun Composer(state: ThreadState, onAction: (ThreadAction) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge.copy(
            bottomStart = androidx.compose.foundation.shape.CornerSize(0),
            bottomEnd = androidx.compose.foundation.shape.CornerSize(0),
        ),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            Modifier.navigationBarsPadding().imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.problem?.let {
                Text(
                    stringResource(if (it == Problem.OFFLINE) R.string.send_offline else R.string.send_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (state.report.status == ReportStatus.TO_VALIDATE) Verdict(state.sending, onAction)
            state.attached?.let { bitmap ->
                Box {
                    Image(bitmap, stringResource(R.string.capture), Modifier.heightIn(max = 96.dp).clip(RoundedCornerShape(12.dp)))
                    IconAction(R.drawable.ic_close, R.string.remove_capture, { onAction(ThreadAction.Detach) }, Modifier.align(Alignment.TopEnd))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                TextField(
                    value = state.draft,
                    onValueChange = { onAction(ThreadAction.Draft(it)) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.reply_to_claude)) },
                    trailingIcon = { IconAction(R.drawable.ic_add_photo, R.string.add_capture, { onAction(ThreadAction.Attach) }) },
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                val ready = state.draft.isNotBlank() || state.attached != null
                FilledTonalIconButton(
                    onClick = { onAction(if (ready) ThreadAction.Send else ThreadAction.Dictate) },
                    modifier = Modifier.size(56.dp),
                    enabled = !state.sending,
                ) {
                    when {
                        state.sending -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        ready -> Glyph(R.drawable.ic_send, label = stringResource(R.string.send))
                        else -> Glyph(R.drawable.ic_mic, label = stringResource(R.string.dictate))
                    }
                }
            }
        }
    }
}

@Composable
private fun Verdict(sending: Boolean, onAction: (ThreadAction) -> Unit) {
    val height = ButtonDefaults.MediumContainerHeight
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            { onAction(ThreadAction.StillBroken) },
            Modifier.weight(1f).heightIn(height),
            enabled = !sending,
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) { Text(stringResource(R.string.still_broken), style = ButtonDefaults.textStyleFor(height), maxLines = 1) }
        Button(
            { onAction(ThreadAction.Fixed) },
            Modifier.weight(1f).heightIn(height),
            enabled = !sending,
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            Glyph(R.drawable.ic_check)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.its_fixed), style = ButtonDefaults.textStyleFor(height), maxLines = 1)
        }
    }
}

@Composable
private fun MoreMenu(report: Report, onAction: (ThreadAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun pick(action: ThreadAction) {
        open = false
        onAction(action)
    }
    Box {
        IconAction(R.drawable.ic_more_vert, R.string.more, { open = true })
        DropdownMenu(open, { open = false }, containerColor = MaterialTheme.colorScheme.surfaceBright) {
            DropdownMenuItem(
                { Text(stringResource(R.string.open_on_github)) },
                { pick(ThreadAction.OpenOnGitHub) },
                leadingIcon = { Glyph(R.drawable.ic_open_in_new) },
            )
            if (report.open) {
                DropdownMenuItem(
                    { Text(stringResource(if (report.automatic) R.string.relaunch_claude else R.string.ask_claude)) },
                    { pick(ThreadAction.Relaunch) },
                    leadingIcon = { Glyph(R.drawable.ic_build) },
                )
                DropdownMenuItem(
                    { Text(stringResource(R.string.close_report)) },
                    { pick(ThreadAction.Close) },
                    leadingIcon = { Glyph(R.drawable.ic_close) },
                )
            } else {
                DropdownMenuItem(
                    { Text(stringResource(R.string.reopen_report)) },
                    { pick(ThreadAction.Reopen) },
                    leadingIcon = { Glyph(R.drawable.ic_undo) },
                )
            }
        }
    }
}

package io.github.hagridlevrai.sidetrip.ui.report

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.ReportContext
import io.github.hagridlevrai.sidetrip.data.ReportKind
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.ui.AppIcon
import io.github.hagridlevrai.sidetrip.ui.Glyph
import io.github.hagridlevrai.sidetrip.ui.IconAction
import io.github.hagridlevrai.sidetrip.ui.SectionTitle
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.steadyShapes
import io.github.hagridlevrai.sidetrip.ui.tileColors

data class EditorState(
    val app: StoreApp? = null,
    val apps: List<StoreApp> = emptyList(),
    val picture: Bitmap? = null,
    /** A picture was given but could not be read. */
    val pictureLost: Boolean = false,
    val marks: List<Mark> = emptyList(),
    val tool: Tool = Tool.CIRCLE,
    val kind: ReportKind = ReportKind.BUG,
    val text: String = "",
    val autoFix: Boolean = true,
    val context: ReportContext,
    val sending: Boolean = false,
    val problem: Problem? = null,
    /** The tester wrote or drew something: closing would lose it. */
    val started: Boolean = false,
)

sealed interface EditorAction {
    data object Close : EditorAction

    data object PickPicture : EditorAction

    data object RemovePicture : EditorAction

    data class Pick(val tool: Tool) : EditorAction

    data class Add(val mark: Mark) : EditorAction

    data object Undo : EditorAction

    data class Kind(val kind: ReportKind) : EditorAction

    data class Text(val text: String) : EditorAction

    data object Dictate : EditorAction

    data class Choose(val app: StoreApp?) : EditorAction

    data class AutoFix(val on: Boolean) : EditorAction

    data object Send : EditorAction
}

val ReportKind.title: Int
    @StringRes get() = when (this) {
        ReportKind.CRASH -> R.string.kind_crash
        ReportKind.SLOW -> R.string.kind_slow
        ReportKind.BUG -> R.string.kind_bug
        ReportKind.IDEA -> R.string.kind_idea
    }

@Composable
fun EditorScreen(state: EditorState, onAction: (EditorAction) -> Unit, modifier: Modifier = Modifier) {
    var details by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    fun close() {
        if (state.started && !state.sending) leaving = true else onAction(EditorAction.Close)
    }
    BackHandler(enabled = state.started && !state.sending) { leaving = true }
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.report_title)) },
                navigationIcon = { IconAction(R.drawable.ic_close, R.string.close_without_sending, ::close) },
                colors = barColors(),
            )
        },
        bottomBar = { SendBar(state, onAction) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        ) {
            if (state.picture == null) EmptyPicture(state.pictureLost, onAction) else Picture(state, state.picture, onAction)
            KindPicker(state.kind, Modifier.padding(top = 16.dp)) { onAction(EditorAction.Kind(it)) }
            OutlinedTextField(
                value = state.text,
                onValueChange = { onAction(EditorAction.Text(it)) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                label = { Text(stringResource(R.string.description)) },
                placeholder = { Text(stringResource(if (state.kind == ReportKind.IDEA) R.string.idea_hint else R.string.bug_hint)) },
                trailingIcon = { IconAction(R.drawable.ic_mic, R.string.dictate, { onAction(EditorAction.Dictate) }) },
                minLines = 3,
                maxLines = 8,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SegmentedListItem(
                    onClick = { details = true },
                    shapes = ListItemDefaults.segmentedShapes(0, 2),
                    colors = tileColors(),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Glyph(R.drawable.ic_attach_file) },
                    supportingContent = { Text(contextLine(state), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                ) { Text(stringResource(R.string.context)) }
                SegmentedListItem(
                    checked = state.autoFix,
                    onCheckedChange = { onAction(EditorAction.AutoFix(it)) },
                    shapes = steadyShapes(1, 2),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceBright,
                        selectedContainerColor = MaterialTheme.colorScheme.surfaceBright,
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        selectedLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics { role = Role.Switch },
                    leadingContent = { Glyph(R.drawable.ic_build) },
                    supportingContent = { Text(stringResource(R.string.auto_fix_text)) },
                    trailingContent = { CheckSwitch(state.autoFix) },
                ) { Text(stringResource(R.string.auto_fix)) }
            }
        }
    }
    if (details) ContextSheet(state, onAction) { details = false }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.discard_title)) },
            text = { Text(stringResource(R.string.discard_text)) },
            confirmButton = {
                TextButton({
                    leaving = false
                    onAction(EditorAction.Close)
                }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.keep_writing)) } },
        )
    }
}

@Composable
fun CheckSwitch(checked: Boolean) {
    Switch(
        checked,
        null,
        thumbContent = if (checked) {
            { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(SwitchDefaults.IconSize)) }
        } else {
            null
        },
    )
}

@Composable
private fun contextLine(state: EditorState): String {
    if (state.app == null) return stringResource(R.string.choose_app)
    val app = listOfNotNull(state.app.name, state.context.versionName).joinToString(" ")
    val log = if (state.context.log.isNullOrBlank()) null else stringResource(R.string.log).lowercase()
    return listOfNotNull(app, state.context.device, state.context.android, log).joinToString(", ")
}

@Composable
private fun EmptyPicture(lost: Boolean, onAction: (EditorAction) -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton({ onAction(EditorAction.PickPicture) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                Glyph(R.drawable.ic_add_photo, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.add_capture))
            }
            Text(
                stringResource(if (lost) R.string.picture_lost else R.string.share_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = if (lost) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Picture(state: EditorState, picture: Bitmap, onAction: (EditorAction) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(contentAlignment = Alignment.TopEnd) {
            AnnotatedPicture(
                picture,
                state.marks,
                state.tool,
                { onAction(EditorAction.Add(it)) },
                stringResource(R.string.capture_to_annotate),
                Modifier.heightIn(max = 420.dp).drawRounded(MaterialTheme.shapes.extraLarge),
            )
        }
        HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.overlap(30.dp),
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = MaterialTheme.colorScheme.surfaceBright,
            ),
            expandedShadowElevation = 3.dp,
        ) {
            ToolButton(Tool.CIRCLE, state.tool, R.drawable.ic_draw, R.string.tool_circle, onAction)
            ToolButton(Tool.ARROW, state.tool, R.drawable.ic_arrow_outward, R.string.tool_arrow, onAction)
            ToolButton(Tool.BLUR, state.tool, R.drawable.ic_blur_on, R.string.tool_blur, onAction)
            if (state.marks.isEmpty()) {
                IconAction(R.drawable.ic_delete, R.string.remove_capture, { onAction(EditorAction.RemovePicture) })
            } else {
                IconAction(R.drawable.ic_undo, R.string.undo, { onAction(EditorAction.Undo) })
            }
        }
    }
}

/** Rounded for the eye only: with `clip`, a finger landing in a corner would not be noticed. */
private fun Modifier.drawRounded(shape: Shape) = drawWithCache {
    val corners = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    onDrawWithContent { clipPath(corners) { this@onDrawWithContent.drawContent() } }
}

/** Moves up over what comes before, and takes that much less room. */
private fun Modifier.overlap(height: Dp) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height - height.roundToPx()).coerceAtLeast(0)) { placeable.place(0, -height.roundToPx()) }
}

@Composable
private fun ToolButton(tool: Tool, selected: Tool, @DrawableRes icon: Int, @StringRes label: Int, onAction: (EditorAction) -> Unit) {
    IconToggleButton(
        checked = tool == selected,
        onCheckedChange = { onAction(EditorAction.Pick(tool)) },
        shapes = IconButtonDefaults.toggleableShapes(),
        colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) { Glyph(icon, label = stringResource(label)) }
}

@Composable
private fun KindPicker(selected: ReportKind, modifier: Modifier = Modifier, onSelect: (ReportKind) -> Unit) {
    ConnectedChoice(ReportKind.entries, selected, onSelect, modifier) { stringResource(it.title) }
}

/** Material's connected button group: one choice among a few, side by side. */
@Composable
fun <T> ConnectedChoice(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (T) -> String,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { index, option ->
            val checked = option == selected
            ToggleButton(
                checked = checked,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            ) {
                if (checked) {
                    Glyph(R.drawable.ic_check, Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                }
                Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SendBar(state: EditorState, onAction: (EditorAction) -> Unit) {
    Column(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .navigationBarsPadding()
            .imePadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.problem?.let {
            Text(
                stringResource(if (it == Problem.OFFLINE) R.string.send_offline else R.string.send_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val height = ButtonDefaults.MediumContainerHeight
        Button(
            onClick = { onAction(EditorAction.Send) },
            modifier = Modifier.fillMaxWidth().heightIn(height),
            enabled = !state.sending && (state.text.isNotBlank() || state.picture != null),
            contentPadding = ButtonDefaults.contentPaddingFor(height),
        ) {
            if (state.sending) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.sending), style = ButtonDefaults.textStyleFor(height))
            } else {
                Glyph(R.drawable.ic_send)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.send), style = ButtonDefaults.textStyleFor(height))
            }
        }
    }
}

/** Everything that leaves with the report, and the app it is about. */
@Composable
private fun ContextSheet(state: EditorState, onAction: (EditorAction) -> Unit, onDismiss: () -> Unit) {
    val context = state.context
    ModalBottomSheet(onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item { SectionTitle(stringResource(R.string.which_app)) }
            itemsIndexed(state.apps, key = { _, app -> app.id }) { index, app ->
                SegmentedListItem(
                    selected = app.id == state.app?.id,
                    onClick = { onAction(EditorAction.Choose(app)) },
                    shapes = ListItemDefaults.segmentedShapes(index, state.apps.size),
                    colors = tileColors(),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { AppIcon(app, size = 40.dp) },
                    supportingContent = { Text(app.installed?.versionName ?: stringResource(R.string.not_installed)) },
                    trailingContent = if (app.id == state.app?.id) {
                        { Glyph(R.drawable.ic_check) }
                    } else {
                        null
                    },
                ) { Text(app.name) }
            }
            item { SectionTitle(stringResource(R.string.sent_with_report), Modifier.padding(top = 8.dp)) }
            val lines = buildList {
                add(R.string.phone to context.device)
                add(R.string.system to context.android)
                context.screen?.let { add(R.string.screen to it) }
            }
            itemsIndexed(lines) { index, (label, value) ->
                val count = lines.size + context.extras.size
                ContextLine(stringResource(label), value, index, count)
            }
            itemsIndexed(context.extras.toList()) { index, (label, value) ->
                ContextLine(label, value, lines.size + index, lines.size + context.extras.size)
            }
            item { SectionTitle(stringResource(R.string.log), Modifier.padding(top = 8.dp)) }
            item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
                    val log = context.log
                    if (log.isNullOrBlank()) {
                        Text(
                            stringResource(R.string.no_log),
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            log.lines().takeLast(40).joinToString("\n"),
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextLine(label: String, value: String, index: Int, count: Int) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = tileColors(),
        supportingContent = { Text(value) },
    ) { Text(label) }
}

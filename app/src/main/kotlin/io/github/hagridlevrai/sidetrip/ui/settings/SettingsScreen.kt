package io.github.hagridlevrai.sidetrip.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.materialkolor.hct.Hct
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.Accent
import io.github.hagridlevrai.sidetrip.data.Settings
import io.github.hagridlevrai.sidetrip.data.SyncStatus
import io.github.hagridlevrai.sidetrip.data.ThemeMode
import io.github.hagridlevrai.sidetrip.ui.Glyph
import io.github.hagridlevrai.sidetrip.ui.MainBar
import io.github.hagridlevrai.sidetrip.ui.MainTab
import io.github.hagridlevrai.sidetrip.ui.SectionTitle
import io.github.hagridlevrai.sidetrip.ui.Tile
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.dateInSentence
import io.github.hagridlevrai.sidetrip.ui.report.CheckSwitch
import io.github.hagridlevrai.sidetrip.ui.report.ConnectedChoice
import io.github.hagridlevrai.sidetrip.ui.steadyShapes
import io.github.hagridlevrai.sidetrip.ui.theme.hasWallpaperColors
import io.github.hagridlevrai.sidetrip.ui.theme.isDark
import io.github.hagridlevrai.sidetrip.ui.theme.schemeFor
import io.github.hagridlevrai.sidetrip.ui.tileColors
import java.time.Instant

data class SettingsState(
    val settings: Settings,
    val sync: SyncStatus = SyncStatus(),
    val notifications: Boolean = true,
    val canInstall: Boolean = true,
    val version: String = "",
    val reportsWaiting: Int = 0,
)

sealed interface SettingsAction {
    data class Theme(val mode: ThemeMode) : SettingsAction

    data class Color(val accent: Accent) : SettingsAction

    data class Interval(val minutes: Int) : SettingsAction

    data class AutoFix(val on: Boolean) : SettingsAction

    data object Repository : SettingsAction

    data object Notifications : SettingsAction

    data object Installs : SettingsAction

    data object Source : SettingsAction

    data object Licenses : SettingsAction
}

private data class Swatch(@param:StringRes val name: Int, val argb: Long)

private val Swatches = listOf(
    Swatch(R.string.color_blue, 0xFF005AC2),
    Swatch(R.string.color_teal, 0xFF006A63),
    Swatch(R.string.color_green, 0xFF2C6A2E),
    Swatch(R.string.color_yellow, 0xFF795900),
    Swatch(R.string.color_orange, 0xFF984700),
    Swatch(R.string.color_red, 0xFFB3261E),
    Swatch(R.string.color_pink, 0xFFA8365F),
    Swatch(R.string.color_purple, 0xFF6F43C0),
    Swatch(R.string.color_grey, 0xFF5C5F66),
)

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    }

private val Intervals = listOf(15, 60, 360, 0)

private fun intervalLabel(minutes: Int): Int = when (minutes) {
    15 -> R.string.every_15_min
    60 -> R.string.every_hour
    360 -> R.string.every_6_hours
    else -> R.string.never
}

@Composable
fun SettingsScreen(state: SettingsState, onAction: (SettingsAction) -> Unit, onTab: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    val settings = state.settings
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.settings), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.headlineMedium)
                },
                colors = barColors(),
            )
        },
        bottomBar = { MainBar(MainTab.SETTINGS, onTab, state.reportsWaiting) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item { SectionTitle(stringResource(R.string.theme)) }
            item {
                ConnectedChoice(ThemeMode.entries, settings.theme, { onAction(SettingsAction.Theme(it)) }) { stringResource(it.label) }
            }

            item { SectionTitle(stringResource(R.string.accent), Modifier.padding(top = 8.dp)) }
            item { AccentPicker(settings.accent, settings.theme.isDark()) { onAction(SettingsAction.Color(it)) } }

            item { SectionTitle(stringResource(R.string.repository), Modifier.padding(top = 8.dp)) }
            item {
                val last = state.sync.lastSuccess
                val status = if (last == null) {
                    stringResource(R.string.not_checked_yet)
                } else {
                    stringResource(R.string.checked_at, dateInSentence(LocalContext.current, Instant.ofEpochMilli(last)))
                }
                Line(R.drawable.ic_link, settings.account?.repo.orEmpty(), status, 0, 1) { onAction(SettingsAction.Repository) }
            }

            item { SectionTitle(stringResource(R.string.look_for_news), Modifier.padding(top = 8.dp)) }
            item {
                ConnectedChoice(Intervals, settings.syncMinutes, { onAction(SettingsAction.Interval(it)) }) { stringResource(intervalLabel(it)) }
            }

            item { SectionTitle(stringResource(R.string.reports), Modifier.padding(top = 8.dp)) }
            item {
                SegmentedListItem(
                    checked = settings.autoFix,
                    onCheckedChange = { onAction(SettingsAction.AutoFix(it)) },
                    shapes = steadyShapes(0, 1),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceBright,
                        selectedContainerColor = MaterialTheme.colorScheme.surfaceBright,
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        selectedLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.semantics { role = Role.Switch },
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = { Glyph(R.drawable.ic_build) },
                    supportingContent = { Text(stringResource(R.string.auto_fix_default_text)) },
                    trailingContent = { CheckSwitch(settings.autoFix) },
                ) { Text(stringResource(R.string.auto_fix)) }
            }

            item { SectionTitle(stringResource(R.string.permissions), Modifier.padding(top = 8.dp)) }
            item {
                Line(
                    R.drawable.ic_download,
                    stringResource(R.string.install_apps),
                    stringResource(if (state.canInstall) R.string.allowed else R.string.not_allowed),
                    0,
                    2,
                ) { onAction(SettingsAction.Installs) }
            }
            item {
                Line(
                    R.drawable.ic_notifications,
                    stringResource(R.string.notifications),
                    stringResource(if (state.notifications) R.string.allowed else R.string.not_allowed),
                    1,
                    2,
                ) { onAction(SettingsAction.Notifications) }
            }

            item { SectionTitle(stringResource(R.string.about), Modifier.padding(top = 8.dp)) }
            item {
                Line(R.drawable.ic_code, stringResource(R.string.source_code), stringResource(R.string.version_of, state.version), 0, 2) {
                    onAction(SettingsAction.Source)
                }
            }
            item {
                Line(R.drawable.ic_description, stringResource(R.string.licenses), null, 1, 2) { onAction(SettingsAction.Licenses) }
            }
        }
    }
}

@Composable
private fun Line(icon: Int, title: String, text: String?, index: Int, count: Int, onClick: () -> Unit) {
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = tileColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Glyph(icon) },
        supportingContent = text?.let { { Text(it) } },
    ) { Text(title) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentPicker(selected: Accent, dark: Boolean, onSelect: (Accent) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val known = Swatches.any { selected == Accent.Fixed(it.argb.toInt()) }
    Tile {
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (hasWallpaperColors) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .ring(selected == Accent.Wallpaper)
                        .selectable(selected == Accent.Wallpaper, role = Role.RadioButton) { onSelect(Accent.Wallpaper) },
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(
                        if (selected == Accent.Wallpaper) R.drawable.ic_check else R.drawable.ic_wallpaper,
                        label = stringResource(R.string.color_wallpaper),
                    )
                }
            }
            Swatches.forEach { swatch ->
                val accent = Accent.Fixed(swatch.argb.toInt())
                ColorDot(accent, dark, selected == accent, stringResource(swatch.name)) { onSelect(accent) }
            }
            if (!known && selected is Accent.Fixed) {
                ColorDot(selected, dark, true, stringResource(R.string.color_custom)) { custom = true }
            }
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .selectable(false, role = Role.Button) { custom = true },
                contentAlignment = Alignment.Center,
            ) { Glyph(R.drawable.ic_palette, label = stringResource(R.string.color_custom)) }
        }
    }
    if (custom) CustomColorSheet(selected as? Accent.Fixed, dark, { custom = false }, onSelect)
}

@Composable
private fun Modifier.ring(visible: Boolean): Modifier =
    if (visible) border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else this

/** Shows the three colours a choice gives, like Android's own wallpaper colours. */
@Composable
private fun ColorDot(accent: Accent.Fixed, dark: Boolean, selected: Boolean, name: String, onClick: () -> Unit) {
    val scheme = remember(accent, dark) { schemeFor(accent, dark) }
    Box(
        Modifier
            .size(48.dp)
            .ring(selected)
            .padding(if (selected) 6.dp else 0.dp)
            .clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawArc(scheme.primary, 180f, 180f, true)
            drawArc(scheme.secondaryContainer, 90f, 90f, true)
            drawArc(scheme.tertiaryContainer, 0f, 90f, true)
        }
        if (selected) {
            Box(Modifier.size(24.dp).background(scheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_check, Modifier.size(18.dp), tint = scheme.onPrimary)
            }
        }
    }
}

@Composable
private fun CustomColorSheet(current: Accent.Fixed?, dark: Boolean, onDismiss: () -> Unit, onSelect: (Accent) -> Unit) {
    var hue by remember { mutableFloatStateOf(Hct.fromInt((current ?: Accent.Default).argb).hue.toFloat()) }
    // The same strength as the ready-made colours: only the hue is left to choose.
    val accent = Accent.Fixed(Hct.from(hue.toDouble(), 50.0, 40.0).toInt())
    ModalBottomSheet(onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ColorDot(accent, dark, false, stringResource(R.string.color_custom)) {}
                Text(stringResource(R.string.color_custom), style = MaterialTheme.typography.titleLarge)
            }
            HueSlider(hue) { hue = it }
            Button(
                {
                    onSelect(accent)
                    onDismiss()
                },
                Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.use_this_color)) }
        }
    }
}

@Composable
private fun HueSlider(hue: Float, onChange: (Float) -> Unit) {
    val label = stringResource(R.string.hue)
    val rainbow = remember { Brush.horizontalGradient((0..360 step 20).map { Color(Hct.from(it.toDouble(), 50.0, 62.0).toInt()) }) }
    val state = remember { SliderState(hue, 0, 0f..360f) }.also { it.value = hue }
    Slider(
        state = state,
        onValueChange = onChange,
        modifier = Modifier.semantics { contentDescription = label },
        track = { Box(Modifier.fillMaxWidth().height(20.dp).clip(CircleShape).background(rainbow)) },
        colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.onSurface),
    )
}

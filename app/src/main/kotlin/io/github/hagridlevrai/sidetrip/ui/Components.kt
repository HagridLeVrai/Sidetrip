package io.github.hagridlevrai.sidetrip.ui

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.StoreApp

/** Colours of the grouped lists: light tiles on a tinted ground, in both themes. */
@Composable
fun tileColors(): ListItemColors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceBright)

/** For lines with a checkbox or a switch: ticking one is not a selection, its corners stay put. */
@Composable
fun steadyShapes(index: Int, count: Int): ListItemShapes =
    ListItemDefaults.segmentedShapes(index, count).let { it.copy(selectedShape = it.shape) }

@Composable
fun barColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            Modifier.weight(1f).semantics { heading() },
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleSmall,
        )
        trailing()
    }
}

@Composable
fun Glyph(@DrawableRes id: Int, modifier: Modifier = Modifier, label: String? = null, tint: Color? = null) {
    if (tint == null) {
        Icon(painterResource(id), label, modifier)
    } else {
        Icon(painterResource(id), label, modifier, tint)
    }
}

@Composable
fun IconAction(@DrawableRes id: Int, @StringRes label: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick, modifier) { Glyph(id, label = stringResource(label)) }
}

@Composable
fun BackButton(onBack: () -> Unit) = IconAction(R.drawable.ic_arrow_back, R.string.back, onBack)

/** The app's own icon, or its first letter until there is one. */
@Composable
fun AppIcon(app: StoreApp?, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val shape = RoundedCornerShape(size / 4)
    val icon = app?.icon
    val bitmap = remember(icon) { icon?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    if (bitmap != null) {
        Image(bitmap, null, modifier.size(size).clip(shape), contentScale = ContentScale.Crop)
    } else {
        Box(
            modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                app?.name?.firstOrNull()?.uppercase() ?: "?",
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = if (size >= 64.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            )
        }
    }
}

/** Round badge in front of a list line. */
@Composable
fun Badge(@DrawableRes id: Int, container: Color, content: Color, modifier: Modifier = Modifier, label: String? = null) {
    Box(modifier.size(40.dp).background(container, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(id), label, tint = content)
    }
}

@Composable
fun Tile(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** What went wrong and the one thing to do about it. */
@Composable
fun ProblemCard(problem: Problem, onFix: () -> Unit, modifier: Modifier = Modifier) {
    val (text, action) = when (problem) {
        Problem.OFFLINE -> R.string.problem_offline to R.string.retry
        Problem.BAD_TOKEN -> R.string.problem_token to R.string.change_token
        Problem.NO_ACCESS -> R.string.problem_access to R.string.check_access
        Problem.BUSY -> R.string.problem_busy to R.string.retry
        Problem.UNKNOWN -> R.string.problem_unknown to R.string.retry
    }
    NoticeCard(stringResource(text), stringResource(action), onFix, modifier, serious = problem != Problem.OFFLINE)
}

@Composable
fun NoticeCard(
    text: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    serious: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (serious) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (serious) colors.onErrorContainer else colors.onSecondaryContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            Button(
                onAction,
                colors = if (serious) {
                    ButtonDefaults.buttonColors(containerColor = colors.onErrorContainer, contentColor = colors.errorContainer)
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) { Text(action) }
        }
    }
}

/** An empty screen says what will come and what to do meanwhile. */
@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Badge(icon, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

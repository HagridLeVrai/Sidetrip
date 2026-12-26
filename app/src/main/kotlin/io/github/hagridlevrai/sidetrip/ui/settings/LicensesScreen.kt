package io.github.hagridlevrai.sidetrip.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.ui.BackButton
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.tileColors

private data class Component(val name: String, val license: String, val url: String)

private val Components = listOf(
    Component("AndroidX, Jetpack Compose, Material 3", "Apache 2.0", "https://developer.android.com/jetpack"),
    Component("Kotlin, coroutines, serialization", "Apache 2.0", "https://kotlinlang.org"),
    Component("OkHttp", "Apache 2.0", "https://square.github.io/okhttp/"),
    Component("MaterialKolor", "MIT", "https://github.com/jordond/MaterialKolor"),
    Component("Material Symbols", "Apache 2.0", "https://github.com/google/material-design-icons"),
    Component("Google Sans Flex", "SIL Open Font License 1.1", "https://github.com/googlefonts/googlesans-flex"),
)

@Composable
fun LicensesScreen(modifier: Modifier = Modifier, onBack: () -> Unit) {
    val browser = LocalUriHandler.current
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.licenses)) }, navigationIcon = { BackButton(onBack) }, colors = barColors())
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(Components) { index, component ->
                SegmentedListItem(
                    onClick = { browser.openUri(component.url) },
                    shapes = ListItemDefaults.segmentedShapes(index, Components.size),
                    colors = tileColors(),
                    supportingContent = { Text(component.license) },
                ) { Text(component.name) }
            }
        }
    }
}

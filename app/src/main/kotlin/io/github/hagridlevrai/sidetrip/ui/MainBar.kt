package io.github.hagridlevrai.sidetrip.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import io.github.hagridlevrai.sidetrip.R

enum class MainTab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int, @param:DrawableRes val selectedIcon: Int) {
    APPS(R.string.apps, R.drawable.ic_apps, R.drawable.ic_apps_filled),
    REPORTS(R.string.reports, R.drawable.ic_forum, R.drawable.ic_forum_filled),
    SETTINGS(R.string.settings, R.drawable.ic_settings, R.drawable.ic_settings_filled),
}

@Composable
fun MainBar(selected: MainTab, onSelect: (MainTab) -> Unit, reportsWaiting: Int = 0) {
    ShortNavigationBar {
        MainTab.entries.forEach { tab ->
            ShortNavigationBarItem(
                selected = tab == selected,
                onClick = { if (tab != selected) onSelect(tab) },
                icon = {
                    BadgedBox({ if (tab == MainTab.REPORTS && reportsWaiting > 0) Badge { Text(reportsWaiting.toString()) } }) {
                        Glyph(if (tab == selected) tab.selectedIcon else tab.icon)
                    }
                },
                label = { Text(stringResource(tab.label), fontWeight = if (tab == selected) FontWeight.SemiBold else null) },
                colors = ShortNavigationBarItemDefaults.colors(selectedTextColorTopIconPosition = MaterialTheme.colorScheme.onSurface),
            )
        }
    }
}

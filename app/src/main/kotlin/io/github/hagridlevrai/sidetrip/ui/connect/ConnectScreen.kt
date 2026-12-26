package io.github.hagridlevrai.sidetrip.ui.connect

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.ui.BackButton
import io.github.hagridlevrai.sidetrip.ui.Glyph
import io.github.hagridlevrai.sidetrip.ui.IconAction
import io.github.hagridlevrai.sidetrip.ui.barColors
import io.github.hagridlevrai.sidetrip.ui.tileColors

enum class ConnectProblem { BAD_NAME, OFFLINE, BAD_TOKEN, NO_ACCESS, NO_ISSUES, UNKNOWN }

data class ConnectState(
    val repo: String = "",
    val token: String = "",
    val checking: Boolean = false,
    val problem: ConnectProblem? = null,
    val canGoBack: Boolean = false,
)

private val RepoName = Regex("""[\w.-]+/[\w.-]+""")

/** Accepts `owner/name` as well as the address copied from the browser. */
fun cleanRepo(input: String): String? =
    input.trim().removePrefix("https://").removePrefix("http://").removePrefix("github.com/").removeSuffix("/").removeSuffix(".git")
        .takeIf { RepoName.matches(it) }

/** GitHub's token page, filled in except for the repository, which only its owner can pick. */
fun tokenPage(repo: String?): Uri = Uri.parse("https://github.com/settings/personal-access-tokens/new").buildUpon()
    .appendQueryParameter("name", "Sidetrip")
    .appendQueryParameter("description", "Lire les APK et envoyer les retours depuis le téléphone")
    .appendQueryParameter("expires_in", "366")
    .apply { repo?.substringBefore('/')?.let { appendQueryParameter("target_name", it) } }
    .appendQueryParameter("contents", "write")
    .appendQueryParameter("issues", "write")
    .build()

@Composable
fun ConnectScreen(
    state: ConnectState,
    onRepo: (String) -> Unit,
    onToken: (String) -> Unit,
    onOpenTokenPage: (Uri) -> Unit,
    onConnect: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(title = {}, navigationIcon = { if (state.canGoBack) BackButton(onBack) }, colors = barColors())
        },
        bottomBar = {
            BigButton(
                stringResource(R.string.connect),
                enabled = !state.checking && state.repo.isNotBlank() && state.token.isNotBlank(),
                busy = state.checking,
                onClick = onConnect,
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.connect_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.connect_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                state.repo,
                onRepo,
                Modifier.fillMaxWidth().padding(top = 8.dp),
                label = { Text(stringResource(R.string.private_repository)) },
                placeholder = { Text(stringResource(R.string.repo_example)) },
                singleLine = true,
                isError = state.problem == ConnectProblem.BAD_NAME || state.problem == ConnectProblem.NO_ACCESS,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.token_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton({ onOpenTokenPage(tokenPage(cleanRepo(state.repo))) }) {
                    Glyph(R.drawable.ic_open_in_new, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.create_token))
                }
            }
            OutlinedTextField(
                state.token,
                onToken,
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.token)) },
                singleLine = true,
                isError = state.problem == ConnectProblem.BAD_TOKEN,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    if (visible) {
                        IconAction(R.drawable.ic_visibility_off, R.string.hide_token, { visible = false })
                    } else {
                        IconAction(R.drawable.ic_visibility, R.string.show_token, { visible = true })
                    }
                },
                supportingText = { Text(stringResource(R.string.token_storage)) },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            )
            state.problem?.let {
                Text(
                    stringResource(
                        when (it) {
                            ConnectProblem.BAD_NAME -> R.string.connect_bad_name
                            ConnectProblem.OFFLINE -> R.string.connect_offline
                            ConnectProblem.BAD_TOKEN -> R.string.connect_bad_token
                            ConnectProblem.NO_ACCESS -> R.string.connect_no_access
                            ConnectProblem.NO_ISSUES -> R.string.connect_no_issues
                            ConnectProblem.UNKNOWN -> R.string.connect_unknown
                        },
                    ),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** The two permissions Sidetrip lives on, asked for once, with the reason. */
@Composable
fun PermissionsScreen(
    canInstall: Boolean,
    canNotify: Boolean,
    onInstalls: () -> Unit,
    onNotifications: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier,
        topBar = { TopAppBar(title = {}, colors = barColors()) },
        bottomBar = { BigButton(stringResource(R.string.start), onClick = onDone) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.permissions_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.permissions_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PermissionLine(R.drawable.ic_download, R.string.install_apps, R.string.install_apps_text, canInstall, 0, onInstalls)
            PermissionLine(R.drawable.ic_notifications, R.string.notifications, R.string.notifications_text, canNotify, 1, onNotifications)
        }
    }
}

@Composable
private fun PermissionLine(icon: Int, title: Int, text: Int, granted: Boolean, index: Int, onAllow: () -> Unit) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index, 2),
        colors = tileColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Glyph(icon) },
        supportingContent = { Text(stringResource(text)) },
        trailingContent = {
            if (granted) {
                Glyph(R.drawable.ic_check, label = stringResource(R.string.allowed), tint = MaterialTheme.colorScheme.primary)
            } else {
                FilledTonalButton(onAllow) { Text(stringResource(R.string.allow)) }
            }
        },
    ) { Text(stringResource(title)) }
}

@Composable
private fun BigButton(text: String, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    val height = ButtonDefaults.MediumContainerHeight
    Button(
        onClick,
        Modifier.navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 16.dp).fillMaxWidth().heightIn(height),
        enabled = enabled,
        contentPadding = ButtonDefaults.contentPaddingFor(height),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            Text(text, style = ButtonDefaults.textStyleFor(height))
        }
    }
}

package io.github.hagridlevrai.sidetrip

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hagridlevrai.sidetrip.data.ReportKind
import io.github.hagridlevrai.sidetrip.ui.Incoming
import io.github.hagridlevrai.sidetrip.ui.SidetripRoot
import io.github.hagridlevrai.sidetrip.ui.report.EditorInput
import io.github.hagridlevrai.sidetrip.ui.theme.SidetripTheme
import io.github.hagridlevrai.sidetrip.ui.theme.isDark
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val incoming = Channel<Incoming>(Channel.BUFFERED)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // After a rotation, the intent has already been followed.
        if (savedInstanceState == null) read(intent)
        setContent {
            val settings by graph.settings.settings.collectAsStateWithLifecycle()
            val dark = settings.theme.isDark()
            LaunchedEffect(dark) {
                // The chosen theme may differ from the phone's: the icons of the bars follow the choice.
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
            }
            SidetripTheme(settings.theme, settings.accent) {
                SidetripRoot(graph, incoming.receiveAsFlow())
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    override fun onStart() {
        super.onStart()
        graph.visible = true
        graph.store.refreshInstalled()
        val last = graph.sync.status.value.lastSuccess ?: 0
        if (graph.settings.current.account != null && System.currentTimeMillis() - last > 30_000) {
            graph.scope.launch { graph.sync.sync() }
        }
    }

    override fun onStop() {
        graph.visible = false
        super.onStop()
    }

    private fun read(intent: Intent?) {
        when (intent?.action) {
            ACTION_APP -> intent.getStringExtra(EXTRA_APP)?.let {
                // Installing without a tap is reserved to our own notifications.
                val ours = intent.getStringExtra(EXTRA_KEY) == graph.settings.privateKey
                incoming.trySend(Incoming.App(it, ours && intent.getBooleanExtra(EXTRA_INSTALL, false)))
            }
            ACTION_THREAD -> incoming.trySend(Incoming.Thread(intent.getIntExtra(EXTRA_NUMBER, 0)))
            Intent.ACTION_SEND -> incoming.trySend(
                Incoming.Report(
                    EditorInput(
                        picture = intent.picture(),
                        text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty(),
                        fromElsewhere = true,
                    ),
                ),
            )
            ACTION_REPORT -> incoming.trySend(Incoming.Report(intent.fromProbe()))
        }
    }

    private fun Intent.picture(): Uri? = IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)

    /** See the `probe` module for the other side of this conversation. */
    private fun Intent.fromProbe() = EditorInput(
        appId = getStringExtra("app"),
        versionCode = getLongExtra("versionCode", -1).takeIf { it >= 0 },
        versionName = getStringExtra("versionName"),
        kind = ReportKind.of(getStringExtra("kind")),
        text = getStringExtra(Intent.EXTRA_TEXT).orEmpty(),
        // After a crash there is no app left to go back to.
        fromElsewhere = getStringExtra("kind") != ReportKind.CRASH.label,
        picture = picture(),
        log = getStringExtra("log"),
        extras = getBundleExtra("details")?.let { bundle ->
            bundle.keySet().associateWith { bundle.getString(it).orEmpty() }.filterValues { it.isNotEmpty() }
        }.orEmpty(),
    )

    companion object {
        const val ACTION_REPORT = "io.github.hagridlevrai.sidetrip.REPORT"
        private const val ACTION_APP = "io.github.hagridlevrai.sidetrip.APP"
        private const val ACTION_THREAD = "io.github.hagridlevrai.sidetrip.THREAD"
        private const val EXTRA_APP = "app"
        private const val EXTRA_INSTALL = "install"
        private const val EXTRA_KEY = "key"
        private const val EXTRA_NUMBER = "number"

        fun homeIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        fun appIntent(context: Context, appId: String, install: Boolean = false): Intent = homeIntent(context)
            .setAction(ACTION_APP)
            .putExtra(EXTRA_APP, appId)
            .putExtra(EXTRA_INSTALL, install)
            .putExtra(EXTRA_KEY, context.graph.settings.privateKey)

        fun threadIntent(context: Context, number: Int): Intent = homeIntent(context)
            .setAction(ACTION_THREAD)
            .putExtra(EXTRA_NUMBER, number)
    }
}

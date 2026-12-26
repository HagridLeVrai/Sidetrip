package io.github.hagridlevrai.sidetrip.ui.report

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hagridlevrai.sidetrip.Graph
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.NewReport
import io.github.hagridlevrai.sidetrip.data.ReportContext
import io.github.hagridlevrai.sidetrip.data.ReportKind
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.data.toProblem
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

/** What arrives with a report: from Android's share menu, from the probe inside an app, or from a screen of Sidetrip. */
data class EditorInput(
    val appId: String? = null,
    val versionCode: Long? = null,
    val versionName: String? = null,
    val kind: ReportKind? = null,
    val text: String = "",
    val picture: Uri? = null,
    val log: String? = null,
    val extras: Map<String, String> = emptyMap(),
    /** Comes from another app: once the report is sent, the tester goes back to it. */
    val fromElsewhere: Boolean = false,
)

class EditorViewModel(private val app: Context, private val graph: Graph, private val input: EditorInput) : ViewModel() {
    var state by mutableStateOf(initialState())
        private set

    init {
        input.picture?.let(::load)
    }

    fun load(uri: Uri) {
        viewModelScope.launch {
            val bitmap = try {
                withContext(Dispatchers.IO) { app.readPicture(uri) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
            state = if (bitmap == null) state.copy(pictureLost = true) else state.copy(picture = bitmap, pictureLost = false, marks = emptyList())
        }
    }

    fun dictated(text: String) {
        val before = state.text.trimEnd()
        val added = if (before.isEmpty() || before.last() in ".!?") text.replaceFirstChar(Char::uppercase) else text
        state = state.copy(text = listOf(before, added).filter { it.isNotEmpty() }.joinToString(" "), started = true)
    }

    fun edit(action: EditorAction) {
        state = when (action) {
            EditorAction.RemovePicture -> state.copy(picture = null, marks = emptyList())
            is EditorAction.Pick -> state.copy(tool = action.tool)
            is EditorAction.Add -> state.copy(marks = state.marks + action.mark, started = true)
            EditorAction.Undo -> state.copy(marks = state.marks.dropLast(1))
            is EditorAction.Kind -> state.copy(kind = action.kind)
            is EditorAction.Text -> state.copy(text = action.text, problem = null, started = true)
            is EditorAction.Choose -> state.copy(app = action.app, context = contextFor(action.app))
            is EditorAction.AutoFix -> state.copy(autoFix = action.on)
            else -> state
        }
    }

    fun send(onSent: (Int) -> Unit) {
        if (state.sending) return
        val sent = state
        state = sent.copy(sending = true, problem = null)
        viewModelScope.launch {
            try {
                val picture = sent.picture?.let { withContext(Dispatchers.Default) { exportPicture(it, sent.marks) } }
                val report = graph.reports.send(
                    NewReport(
                        app = sent.app,
                        text = sent.text.ifBlank { app.getString(R.string.see_capture) },
                        kind = sent.kind,
                        capture = picture,
                        autoFix = sent.autoFix,
                        context = sent.context,
                    ),
                )
                onSent(report.number)
            } catch (e: IOException) {
                state = state.copy(sending = false, problem = e.toProblem())
            } catch (e: SerializationException) {
                state = state.copy(sending = false, problem = e.toProblem())
            }
        }
    }

    private fun initialState(): EditorState {
        val apps = graph.store.apps.value
        val chosen = apps.firstOrNull { it.id == input.appId } ?: guess(apps)
        return EditorState(
            app = chosen,
            apps = apps,
            kind = input.kind ?: ReportKind.BUG,
            text = input.text,
            autoFix = graph.settings.current.autoFix,
            context = contextFor(chosen),
        )
    }

    /** A screenshot does not say which app it shows: the last one opened from here is the best bet. */
    private fun guess(apps: List<StoreApp>): StoreApp? {
        if (input.appId != null) return null
        val last = graph.settings.lastLaunched
        return apps.firstOrNull { it.id == last && it.installed != null }
            ?: apps.filter { it.installed != null }.maxByOrNull { it.installed?.updatedAt ?: 0 }
    }

    private fun contextFor(target: StoreApp?): ReportContext {
        // The probe knows the version that was running; otherwise, the installed one.
        val fromProbe = target != null && target.id == input.appId && input.versionCode != null
        val code = if (fromProbe) input.versionCode else target?.installed?.versionCode
        val release = target?.entry?.manifest?.releases?.firstOrNull { it.versionCode == code }
        val done = if (target != null && code != null) graph.settings.checks(target.id, code) else emptySet()
        return ReportContext(
            appName = target?.name ?: app.getString(R.string.no_app),
            versionName = if (fromProbe) input.versionName else target?.installed?.versionName,
            versionCode = code,
            commit = release?.commit,
            device = deviceName(),
            android = "Android ${Build.VERSION.RELEASE}",
            screen = screen(app),
            extras = input.extras,
            checks = release?.checks.orEmpty().map { it to (it in done) },
            log = input.log,
        )
    }

    private fun deviceName(): String {
        val maker = Build.MANUFACTURER.replaceFirstChar(Char::uppercase)
        return if (Build.MODEL.startsWith(maker, ignoreCase = true)) Build.MODEL else "$maker ${Build.MODEL}"
    }

    private fun screen(context: Context): String {
        val metrics = context.resources.displayMetrics
        val rate = @Suppress("DEPRECATION") context.getSystemService(WindowManager::class.java).defaultDisplay.refreshRate
        return "${metrics.widthPixels} × ${metrics.heightPixels}, ${metrics.densityDpi} dpi, ${rate.toInt()} Hz"
    }
}

internal fun Bitmap.toJpeg(): ByteArray = exportPicture(this, emptyList())

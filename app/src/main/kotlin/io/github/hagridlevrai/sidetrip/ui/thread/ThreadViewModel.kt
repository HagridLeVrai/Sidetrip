package io.github.hagridlevrai.sidetrip.ui.thread

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hagridlevrai.sidetrip.Graph
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.toProblem
import io.github.hagridlevrai.sidetrip.ui.report.readPicture
import io.github.hagridlevrai.sidetrip.ui.report.toJpeg
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

class ThreadViewModel(private val app: Context, private val graph: Graph, val number: Int) : ViewModel() {
    var draft by mutableStateOf("")
    var attached by mutableStateOf<Bitmap?>(null)
        private set
    var sending by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set

    /** Runs while the thread is on screen, so that Claude's answer appears by itself. */
    suspend fun follow() {
        while (true) {
            try {
                graph.reports.refresh(number)
            } catch (_: IOException) {
                // The thread kept on the phone stays readable; the next round may work.
            } catch (_: SerializationException) {
            }
            delay(20_000)
        }
    }

    fun attach(uri: Uri) {
        viewModelScope.launch {
            attached = try {
                withContext(Dispatchers.IO) { app.readPicture(uri) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
    }

    fun detach() {
        attached = null
    }

    fun send() = work {
        val text = draft.ifBlank { app.getString(R.string.see_capture) }
        graph.reports.reply(number, text, picture())
        sent()
    }

    fun answer(text: String) = work { graph.reports.reply(number, text) }

    fun fixed() = work {
        val version = tested()
        val verdict = if (version == null) app.getString(R.string.fixed_message) else app.getString(R.string.fixed_message_in, version)
        graph.reports.confirmFixed(number, withDraft(verdict))
        sent()
    }

    fun stillBroken() = work {
        val version = tested()
        val verdict = if (version == null) app.getString(R.string.broken_message) else app.getString(R.string.broken_message_in, version)
        graph.reports.stillBroken(number, withDraft(verdict), picture())
        sent()
    }

    fun relaunch() = work { graph.reports.relaunch(number) }

    fun close() = work { graph.reports.close(number) }

    fun reopen() = work { graph.reports.reopen(number) }

    private fun tested(): String? =
        graph.reports.report(number)?.appId?.let { graph.store.app(it)?.installed?.versionName }

    private fun withDraft(verdict: String): String = listOf(verdict, draft.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")

    private suspend fun picture(): ByteArray? = attached?.let { withContext(Dispatchers.Default) { it.toJpeg() } }

    private fun sent() {
        draft = ""
        attached = null
    }

    private fun work(block: suspend () -> Unit) {
        if (sending) return
        sending = true
        problem = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: IOException) {
                problem = e.toProblem()
            } catch (e: SerializationException) {
                problem = e.toProblem()
            } finally {
                sending = false
            }
        }
    }
}

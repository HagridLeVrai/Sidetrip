package io.github.hagridlevrai.sidetrip.data

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

enum class Problem { OFFLINE, BAD_TOKEN, NO_ACCESS, BUSY, UNKNOWN }

fun Throwable.toProblem(): Problem = when {
    this is GitHubException && rateLimited -> Problem.BUSY
    this is GitHubException && code == 401 -> Problem.BAD_TOKEN
    this is GitHubException && (code == 403 || code == 404) -> Problem.NO_ACCESS
    this is GitHubException -> Problem.UNKNOWN
    this is IOException -> Problem.OFFLINE
    else -> Problem.UNKNOWN
}

data class SyncStatus(val running: Boolean = false, val lastSuccess: Long? = null, val problem: Problem? = null)

data class SyncOutcome(
    val releases: List<NewRelease> = emptyList(),
    val news: List<ReportNews> = emptyList(),
    val problem: Problem? = null,
)

/** One reading of the repository at a time, whoever asks for it. */
class SyncEngine(
    private val store: StoreRepository,
    private val reports: ReportRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    suspend fun sync(): SyncOutcome = lock.withLock {
        _status.update { it.copy(running = true) }
        try {
            val releases = store.sync()
            val news = reports.sync()
            _status.value = SyncStatus(lastSuccess = clock())
            SyncOutcome(releases, news)
        } catch (e: CancellationException) {
            _status.update { it.copy(running = false) }
            throw e
        } catch (e: IOException) {
            failed(e.toProblem())
        } catch (e: SerializationException) {
            failed(e.toProblem())
        }
    }

    fun reset() {
        _status.value = SyncStatus()
    }

    private fun failed(problem: Problem): SyncOutcome {
        _status.update { it.copy(running = false, problem = problem) }
        return SyncOutcome(problem = problem)
    }
}

package io.github.hagridlevrai.sidetrip.data

import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

data class NewReport(
    val app: StoreApp?,
    val text: String,
    val kind: ReportKind,
    val capture: ByteArray?,
    val autoFix: Boolean,
    val context: ReportContext,
)

/** Something Claude did since the last look, worth a notification. */
data class ReportNews(val report: Report)

/** Reports and their threads: GitHub issues, mirrored on the phone so they open without a network. */
class ReportRepository(
    private val api: GitHubApi,
    private val dir: File,
    private val repo: () -> String?,
) {
    @Serializable
    private data class Cache(
        val since: String? = null,
        val reports: List<Report> = emptyList(),
        /** Last state announced, per report: `status/last message`. */
        val announced: Map<Int, String> = emptyMap(),
    )

    private val cacheFile = File(dir, "reports.json")
    private val captureDir = File(dir, "captures")
    private val lock = Mutex()
    private var cache = readCache()

    private val _reports = MutableStateFlow(cache.reports)
    val reports: StateFlow<List<Report>> = _reports.asStateFlow()

    fun report(number: Int): Report? = _reports.value.firstOrNull { it.number == number }

    /** Fetches what changed and returns the reports that now wait for the tester. */
    suspend fun sync(): List<ReportNews> = lock.withLock {
        val changed = api.issues(cache.since)
        val known = cache.reports.associateBy { it.number }.toMutableMap()
        for (issue in changed) {
            val old = known[issue.number]
            if (old != null && old.updatedAt == issue.updatedAt) continue
            var next = issue.toReport(old)
            if (issue.comments > 0) next = next.withThread(issue, api.comments(issue.number))
            known[issue.number] = next
        }
        val since = changed.maxOfOrNull { it.updatedAt } ?: cache.since
        save(cache.copy(since = since, reports = known.values.sortedByDescending { it.updatedAt }))
        announce()
    }

    /** Reads one thread again, for the screen that shows it. */
    suspend fun refresh(number: Int): Report = lock.withLock { reload(number) }

    suspend fun send(new: NewReport): Report = lock.withLock {
        val repo = repo() ?: throw GitHubException(401, false, "No repository")
        val captures = upload(new.capture)
        val meta = ReportMeta(
            from = TESTER,
            app = new.app?.id,
            versionCode = new.context.versionCode,
            versionName = new.context.versionName,
            kind = new.kind.label,
            captures = captures,
        )
        val labels = buildList {
            add(new.kind.label)
            new.app?.let { add("app:${it.name}".take(50)) }
        }
        val issue = api.createIssue(
            title = ReportCodec.title(new.text),
            body = ReportCodec.issueBody(repo, new.text, meta, new.context),
            labels = labels,
        )
        // From here on the report exists: failing to wake the task must not make the tester send it twice.
        val automatic = new.autoFix && tryToWake(issue.number)
        val report = issue.toReport(null).copy(automatic = automatic)
        put(report)
        report
    }

    suspend fun reply(number: Int, text: String, capture: ByteArray? = null) = lock.withLock {
        comment(number, text, capture)
        val report = report(number)
        if (report?.status == ReportStatus.QUESTION) api.removeLabel(number, Labels.QUESTION)
        // An answer must wake up the task that asked, or that is waiting for more details.
        if (report != null && report.open && report.automatic) wake(number)
        reload(number)
    }

    suspend fun confirmFixed(number: Int, text: String) = lock.withLock {
        comment(number, text, null)
        api.removeLabel(number, Labels.TO_VALIDATE)
        api.setOpen(number, open = false)
        reload(number)
    }

    suspend fun stillBroken(number: Int, text: String, capture: ByteArray? = null) = lock.withLock {
        comment(number, text, capture)
        api.removeLabel(number, Labels.TO_VALIDATE)
        if (report(number)?.automatic == true) wake(number)
        reload(number)
    }

    suspend fun close(number: Int) = lock.withLock {
        api.setOpen(number, open = false, completed = false)
        reload(number)
    }

    suspend fun reopen(number: Int) = lock.withLock {
        api.setOpen(number, open = true)
        reload(number)
    }

    /** A picture attached to a report, downloaded once. */
    suspend fun capture(path: String): File {
        val file = File(captureDir, path.replace('/', '_'))
        if (!file.exists()) {
            val bytes = api.file(path, ReportCodec.FEEDBACK_BRANCH)
            withContext(Dispatchers.IO) {
                captureDir.mkdirs()
                file.writeBytes(bytes)
            }
        }
        return file
    }

    fun clear() {
        dir.deleteRecursively()
        cache = Cache()
        _reports.value = emptyList()
    }

    /** Starts the automatic task on a report it does not have, or that it let down. */
    suspend fun relaunch(number: Int) = lock.withLock {
        api.removeLabel(number, Labels.IN_PROGRESS)
        wake(number)
        reload(number)
    }

    /** The task starts when the report is assigned, so the assignment has to leave first. */
    private suspend fun wake(number: Int) {
        api.unassign(number)
        api.assign(number)
    }

    private suspend fun tryToWake(number: Int): Boolean = try {
        api.assign(number)
        true
    } catch (_: IOException) {
        false
    }

    private suspend fun comment(number: Int, text: String, capture: ByteArray?) {
        val repo = repo() ?: throw GitHubException(401, false, "No repository")
        val meta = ReportMeta(from = TESTER, captures = upload(capture))
        api.comment(number, ReportCodec.commentBody(repo, text, meta))
    }

    private suspend fun upload(capture: ByteArray?): List<String> {
        if (capture == null) return emptyList()
        val path = "feedback/${LocalDate.now()}/${UUID.randomUUID().toString().take(8)}.jpg"
        api.putFile(path, capture, "Capture d'un retour", ReportCodec.FEEDBACK_BRANCH)
        withContext(Dispatchers.IO) {
            captureDir.mkdirs()
            File(captureDir, path.replace('/', '_')).writeBytes(capture)
        }
        return listOf(path)
    }

    private suspend fun reload(number: Int): Report {
        val issue = api.issue(number)
        val comments = if (issue.comments > 0) api.comments(number) else emptyList()
        val report = issue.toReport(report(number)).withThread(issue, comments)
        put(report)
        return report
    }

    private suspend fun put(report: Report) {
        val others = cache.reports.filter { it.number != report.number }
        save(
            cache.copy(
                reports = (others + report).sortedByDescending { it.updatedAt },
                announced = cache.announced + (report.number to report.signature()),
            ),
        )
    }

    private suspend fun announce(): List<ReportNews> {
        val news = cache.reports.filter { it.waitsForMe && cache.announced[it.number] != it.signature() }
        val announced = cache.reports.associate { it.number to it.signature() }
        if (announced != cache.announced) save(cache.copy(announced = announced))
        return news.map(::ReportNews)
    }

    private fun Report.signature(): String = "$status/${messages.lastOrNull { it.author != Author.TESTER }?.id}"

    private suspend fun save(next: Cache) {
        cache = next
        _reports.value = next.reports
        withContext(Dispatchers.IO) { cacheFile.writeAtomically(AppJson.encodeToString(next)) }
    }

    private fun readCache(): Cache =
        runCatching { AppJson.decodeFromString<Cache>(cacheFile.readText()) }.getOrDefault(Cache())

    private companion object {
        const val TESTER = "tester"
    }
}

internal fun Issue.toReport(old: Report?): Report {
    val parsed = ReportCodec.parse(body)
    val meta = parsed.meta
    val first = Message(
        id = 0,
        author = authorOf(meta, user),
        name = user?.login,
        at = createdAt,
        text = parsed.text,
        captures = meta?.captures.orEmpty(),
        choices = meta?.choices.orEmpty(),
        release = meta?.release,
    )
    return Report(
        number = number,
        title = title,
        appId = meta?.app,
        versionCode = meta?.versionCode,
        versionName = meta?.versionName,
        kind = meta?.kind ?: labels.firstOrNull { ReportKind.of(it.name) != null }?.name,
        labels = labels.map { it.name },
        open = state == "open",
        automatic = assignees.isNotEmpty(),
        createdAt = createdAt,
        updatedAt = updatedAt,
        commentCount = comments,
        messages = listOf(first) + old?.messages.orEmpty().drop(1),
        messagesFrom = old?.messagesFrom,
    )
}

internal fun Report.withThread(issue: Issue, comments: List<IssueComment>): Report {
    val replies = comments.map { comment ->
        val parsed = ReportCodec.parse(comment.body)
        Message(
            id = comment.id,
            author = authorOf(parsed.meta, comment.user),
            name = comment.user?.login,
            at = comment.createdAt,
            text = parsed.text,
            captures = parsed.meta?.captures.orEmpty(),
            choices = parsed.meta?.choices.orEmpty(),
            release = parsed.meta?.release,
        )
    }
    return copy(messages = messages.take(1) + replies, messagesFrom = issue.updatedAt)
}

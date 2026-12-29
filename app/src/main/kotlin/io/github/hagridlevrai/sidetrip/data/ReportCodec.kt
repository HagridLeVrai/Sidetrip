package io.github.hagridlevrai.sidetrip.data

import kotlinx.serialization.Serializable
import java.util.Locale

/** Machine-readable part of an issue or a comment, hidden in an HTML comment. */
@Serializable
data class ReportMeta(
    val v: Int = 1,
    /** `tester` or `claude`: both write with the same GitHub account. */
    val from: String? = null,
    val app: String? = null,
    val versionCode: Long? = null,
    val versionName: String? = null,
    val kind: String? = null,
    val captures: List<String> = emptyList(),
    val choices: List<String> = emptyList(),
    val release: Long? = null,
)

data class ParsedBody(val text: String, val meta: ReportMeta?)

/** What the phone adds to a report on its own. */
data class ReportContext(
    val appName: String,
    val versionName: String?,
    val versionCode: Long?,
    val commit: String? = null,
    val device: String,
    val android: String,
    val screen: String? = null,
    val extras: Map<String, String> = emptyMap(),
    val checks: List<Pair<String, Boolean>> = emptyList(),
    val log: String? = null,
)

/**
 * Turns a report into a GitHub issue a human and an AI can both read, and back.
 *
 * The visible text comes first, then the pictures, then the context, then the hidden marker.
 */
object ReportCodec {
    const val FEEDBACK_BRANCH = "feedback"

    /** GitHub refuses bodies over 65 536 characters. */
    private const val MAX_LOG = 40_000
    private const val CONTEXT = "<!-- context -->"
    private val marker = Regex("""<!--\s*sidetrip\s+(\{.*?\})\s*-->""", RegexOption.DOT_MATCHES_ALL)
    private val image = Regex("""!\[[^\]]*]\([^)]*\)""")
    private val anyComment = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)

    /** The report is read in the language it was written in. */
    private fun say(english: String, french: String) = if (Locale.getDefault().language == "fr") french else english

    fun title(text: String): String {
        val line = text.trim().lineSequence().firstOrNull().orEmpty().trim()
        if (line.length <= 60) return line.trimEnd('.').ifEmpty { say("Feedback", "Retour") }
        val cut = line.take(60).substringBeforeLast(' ').trimEnd(',', '.', ';', ':')
        return "$cut…"
    }

    fun issueBody(repo: String, text: String, meta: ReportMeta, context: ReportContext): String = buildString {
        append(text.trim())
        appendCaptures(repo, meta.captures)
        appendLine("\n")
        appendLine(CONTEXT)
        appendLine("| | |")
        appendLine("|---|---|")
        row("App", listOfNotNull(context.appName, context.versionName, context.versionCode?.let { "($it)" }).joinToString(" "))
        context.commit?.let { row("Commit", "`$it`") }
        row(say("Phone", "Téléphone"), context.device)
        row("Android", context.android)
        context.screen?.let { row(say("Screen", "Écran"), it) }
        context.extras.forEach { (k, v) -> row(k, v) }
        if (context.checks.isNotEmpty()) {
            appendLine()
            appendLine("**${say("To check", "Points à vérifier")}**")
            appendLine()
            context.checks.forEach { (label, done) -> appendLine("- [${if (done) "x" else " "}] $label") }
        }
        context.log?.takeIf { it.isNotBlank() }?.let {
            appendLine()
            appendLine("<details><summary>${say("Log", "Journal")}</summary>")
            appendLine()
            appendLine("````text")
            appendLine(it.takeLast(MAX_LOG).trim())
            appendLine("````")
            appendLine("</details>")
        }
        appendLine()
        append(mark(meta))
    }

    fun commentBody(repo: String, text: String, meta: ReportMeta): String = buildString {
        append(text.trim())
        appendCaptures(repo, meta.captures)
        append("\n\n")
        append(mark(meta))
    }

    fun parse(body: String?): ParsedBody {
        val raw = body.orEmpty().replace("\r\n", "\n")
        val meta = marker.findAll(raw).lastOrNull()?.let { match ->
            runCatching { AppJson.decodeFromString<ReportMeta>(match.groupValues[1]) }.getOrNull()
        }
        val text = raw.substringBefore(CONTEXT)
            .replace(anyComment, "")
            .replace(image, "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return ParsedBody(text, meta)
    }

    private fun mark(meta: ReportMeta): String {
        // "-->" inside a text would close the comment early.
        val json = AppJson.encodeToString(meta).replace("--", "-\\u002d").replace(">", "\\u003e")
        return "<!-- sidetrip $json -->"
    }

    private fun StringBuilder.appendCaptures(repo: String, captures: List<String>) {
        captures.forEach { append("\n\n![Capture](https://github.com/$repo/blob/$FEEDBACK_BRANCH/$it?raw=true)") }
    }

    private fun StringBuilder.row(name: String, value: String) {
        fun clean(s: String) = s.replace("|", "\\|").replace('\n', ' ')
        appendLine("| ${clean(name)} | ${clean(value)} |")
    }
}

/** Who wrote a message: the marker first, then the kind of GitHub account. */
fun authorOf(meta: ReportMeta?, user: User?): Author = when {
    meta?.from == "tester" -> Author.TESTER
    meta?.from == "claude" -> Author.CLAUDE
    user?.type == "Bot" -> Author.CLAUDE
    else -> Author.OTHER
}

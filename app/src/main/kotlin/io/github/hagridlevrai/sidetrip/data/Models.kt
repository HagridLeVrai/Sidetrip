package io.github.hagridlevrai.sidetrip.data

import io.github.hagridlevrai.sidetrip.BuildConfig
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Lenient on purpose: an older app must keep reading files written by a newer skill. */
val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/** One app of the store, read from `apps/<id>/app.json` in the store repository. */
@Serializable
data class AppManifest(
    val schema: Int = 1,
    val id: String,
    val name: String,
    /** `owner/name` of the repository that holds the code, when there is one. */
    val source: String? = null,
    val releases: List<Release> = emptyList(),
)

@Serializable
data class Release(
    val versionCode: Long,
    val versionName: String,
    val publishedAt: String? = null,
    /** File name of the APK, next to `app.json`. */
    val apk: String,
    /** Id of the file in the repository's GitHub releases, for an APK too big for git: it is not next to `app.json` then. */
    val asset: Long? = null,
    val size: Long = 0,
    val sha256: String? = null,
    /** SHA-256 of the signing certificate, to spot an update Android would refuse. */
    val certSha256: String? = null,
    val minSdk: Int = 1,
    val summary: String? = null,
    val changes: List<String> = emptyList(),
    val checks: List<String> = emptyList(),
    /** Numbers of the reports this version answers. */
    val fixes: List<Int> = emptyList(),
    val commit: String? = null,
)

/** Where an APK is: a file of the repository, or one of its GitHub releases when [asset] is given. */
@Serializable
data class ApkBlob(val sha: String, val size: Long, val asset: Long? = null)

/** What is kept on the phone for one app of the store. */
@Serializable
data class StoreEntry(
    val manifest: AppManifest,
    val manifestSha: String,
    val iconSha: String? = null,
    /** APKs really present in the repository: old ones may have been removed. */
    val apks: Map<Long, ApkBlob> = emptyMap(),
)

data class InstalledApp(
    val versionCode: Long,
    val versionName: String,
    val certSha256: Set<String> = emptySet(),
    /** When this version was installed, in milliseconds. */
    val updatedAt: Long? = null,
)

sealed interface AppStatus {
    data object New : AppStatus

    data class Update(val from: InstalledApp) : AppStatus

    data class UpToDate(val installed: InstalledApp) : AppStatus

    /** Installed, but signed with another key: Android only accepts a fresh install. */
    data class OtherSignature(val installed: InstalledApp) : AppStatus
}

data class StoreApp(
    val entry: StoreEntry,
    val installed: InstalledApp?,
    val icon: File?,
    val sdk: Int,
) {
    val id: String get() = entry.manifest.id
    val name: String get() = entry.manifest.name

    /** Sidetrip itself, which the store can hold like any other app. */
    val isSidetrip: Boolean get() = id == BuildConfig.APPLICATION_ID

    /** Every version that can still be downloaded on this phone, newest first. */
    val releases: List<Release> =
        entry.manifest.releases
            .filter { it.minSdk <= sdk && it.versionCode in entry.apks }
            .sortedByDescending { it.versionCode }

    val latest: Release? = releases.firstOrNull()

    val status: AppStatus = when {
        installed == null -> AppStatus.New
        latest == null -> AppStatus.UpToDate(installed)
        conflicts(latest) -> AppStatus.OtherSignature(installed)
        latest.versionCode > installed.versionCode -> AppStatus.Update(installed)
        else -> AppStatus.UpToDate(installed)
    }

    val toInstall: Boolean
        get() = latest != null && status !is AppStatus.UpToDate

    /** Version the tester has in hand, or the one about to be installed. */
    val current: Release?
        get() = installed?.let { i -> entry.manifest.releases.firstOrNull { it.versionCode == i.versionCode } } ?: latest

    val conflictsWithInstalled: Boolean get() = status is AppStatus.OtherSignature

    fun size(release: Release): Long = entry.apks[release.versionCode]?.size ?: release.size

    private fun conflicts(release: Release): Boolean {
        val installed = installed ?: return false
        val cert = release.certSha256?.normalizedHash() ?: return false
        return installed.certSha256.isNotEmpty() && cert !in installed.certSha256
    }
}

fun String.normalizedHash(): String = replace(":", "").lowercase()

enum class ReportKind(val label: String) {
    CRASH("crash"),
    SLOW("slow"),
    BUG("bug"),
    IDEA("idea"),
    ;

    companion object {
        fun of(label: String?): ReportKind? = entries.firstOrNull { it.label == label }
    }
}

enum class ReportStatus { SENT, IN_PROGRESS, QUESTION, TO_VALIDATE, DONE }

object Labels {
    const val IN_PROGRESS = "in-progress"
    const val QUESTION = "question"
    const val TO_VALIDATE = "to-validate"
}

@Serializable
enum class Author { TESTER, CLAUDE, OTHER }

@Serializable
data class Message(
    val id: Long,
    val author: Author,
    val name: String? = null,
    val at: String,
    val text: String,
    val captures: List<String> = emptyList(),
    /** Ready-made answers Claude offers with a question. */
    val choices: List<String> = emptyList(),
    /** versionCode of a version that carries the fix. */
    val release: Long? = null,
)

/** A report is a GitHub issue; its thread is the issue text followed by the comments. */
@Serializable
data class Report(
    val number: Int,
    val title: String,
    val appId: String? = null,
    val versionCode: Long? = null,
    val versionName: String? = null,
    val kind: String? = null,
    val labels: List<String> = emptyList(),
    val open: Boolean = true,
    /** Handed to the automatic task: see [GitHubApi.assign]. */
    val automatic: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
    val commentCount: Int = 0,
    val messages: List<Message> = emptyList(),
    val messagesFrom: String? = null,
) {
    val status: ReportStatus
        get() = when {
            !open -> ReportStatus.DONE
            Labels.QUESTION in labels -> ReportStatus.QUESTION
            Labels.TO_VALIDATE in labels -> ReportStatus.TO_VALIDATE
            Labels.IN_PROGRESS in labels -> ReportStatus.IN_PROGRESS
            else -> ReportStatus.SENT
        }

    /** The question waiting for an answer, if any. */
    val question: Message?
        get() = if (status == ReportStatus.QUESTION) messages.lastOrNull { it.author != Author.TESTER } else null

    /** Newest version announced in the thread. */
    val fixedIn: Long? get() = messages.lastOrNull { it.release != null }?.release

    val waitsForMe: Boolean get() = status == ReportStatus.QUESTION || status == ReportStatus.TO_VALIDATE
}

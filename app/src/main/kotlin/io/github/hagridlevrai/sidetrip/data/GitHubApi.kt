package io.github.hagridlevrai.sidetrip.data

import android.util.Base64
import java.io.File
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** @param login GitHub name of the person the token belongs to. */
data class Account(val repo: String, val token: String, val login: String = "")

class GitHubException(val code: Int, val rateLimited: Boolean, message: String) : IOException(message)

@Serializable
data class RepositoryInfo(
    @SerialName("full_name") val fullName: String,
    val private: Boolean = false,
    @SerialName("default_branch") val defaultBranch: String = "main",
    val permissions: Permissions? = null,
) {
    @Serializable
    data class Permissions(val push: Boolean = false, val pull: Boolean = false)
}

@Serializable
data class TreeEntry(val path: String, val type: String, val sha: String, val size: Long = 0)

@Serializable
private data class TreeResponse(val tree: List<TreeEntry> = emptyList())

data class Tree(val etag: String?, val entries: List<TreeEntry>)

@Serializable
data class Issue(
    val number: Int,
    val title: String,
    val body: String? = null,
    val state: String = "open",
    val user: User? = null,
    val labels: List<Label> = emptyList(),
    val assignees: List<User> = emptyList(),
    val comments: Int = 0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("pull_request") val pullRequest: JsonObject? = null,
)

@Serializable
data class IssueComment(
    val id: Long,
    val body: String? = null,
    val user: User? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class User(val login: String, val type: String = "User")

@Serializable
data class Label(val name: String)

@Serializable
private data class GitRef(@SerialName("object") val target: Target) {
    @Serializable
    data class Target(val sha: String)
}

/**
 * The few GitHub calls Sidetrip needs. The token is only ever sent to [base]: OkHttp drops the
 * `Authorization` header when a redirect leaves that host.
 */
class GitHubApi(
    private val http: OkHttpClient,
    private val base: HttpUrl = "https://api.github.com/".toHttpUrl(),
    private val account: () -> Account?,
) {
    suspend fun repository(candidate: Account? = null): RepositoryInfo = fetch(request("", account = candidate))

    suspend fun login(candidate: Account): String {
        val url = base.newBuilder().addPathSegments("user").build()
        return fetch<User>(request("", account = candidate).newBuilder().url(url).build()).login
    }

    /** Every file of the default branch, or null when nothing changed since [etag]. */
    suspend fun tree(branch: String, etag: String?): Tree? {
        val request = request("git/trees/$branch", mapOf("recursive" to "1")).newBuilder()
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        return call(request, accept = setOf(304, 409)) { response ->
            when (response.code) {
                304 -> null
                // A repository without any commit yet.
                409 -> Tree(null, emptyList())
                else -> Tree(response.header("ETag"), response.decode<TreeResponse>().tree)
            }
        }
    }

    suspend fun blob(sha: String): ByteArray = call(request("git/blobs/$sha", accept = RAW)) { it.body.bytes() }

    /** Downloads an APK: from git up to 100 MB, the limit GitHub sets there, from the releases above. */
    suspend fun download(apk: ApkBlob, target: File, onProgress: (Long, Long) -> Unit) {
        val request = when (apk.asset) {
            null -> request("git/blobs/${apk.sha}", accept = RAW)
            else -> request("releases/assets/${apk.asset}", accept = BINARY)
        }
        call(request) { response ->
            val total = response.body.contentLength().takeIf { it > 0 } ?: apk.size
            var done = 0L
            val buffer = ByteArray(64 * 1024)
            target.outputStream().use { out ->
                val input = response.body.byteStream()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    onProgress(done, total)
                }
            }
        }
    }

    suspend fun file(path: String, branch: String): ByteArray =
        call(request("contents/$path", mapOf("ref" to branch), accept = RAW)) { it.body.bytes() }

    /** Adds a file on [branch], which is created from the default branch the first time. */
    suspend fun putFile(path: String, bytes: ByteArray, message: String, branch: String) {
        val body = buildJsonObject {
            put("message", message)
            put("branch", branch)
            put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        suspend fun put() = send(request("contents/$path", method = "PUT", body = body))
        try {
            put()
        } catch (e: GitHubException) {
            // The branch may be missing: with anything else, the second try fails the same way.
            if (e.code != 404 && e.code != 422) throw e
            createBranch(branch)
            put()
        }
    }

    private suspend fun createBranch(name: String) {
        val from = repository().defaultBranch
        val head = fetch<GitRef>(request("git/ref/heads/$from")).target.sha
        val body = buildJsonObject {
            put("ref", "refs/heads/$name")
            put("sha", head)
        }
        // 422: someone created it in the meantime, which is just as good.
        send(request("git/refs", method = "POST", body = body), accept = setOf(422))
    }

    /** Issues of the store, oldest change first; pull requests are left out. */
    suspend fun issues(since: String?): List<Issue> {
        val query = buildMap {
            put("state", "all")
            put("sort", "updated")
            put("direction", "asc")
            if (since != null) put("since", since)
        }
        return pages<Issue>("issues", query).filter { it.pullRequest == null }
    }

    /** Fails when the token was not given the right to the issues. */
    suspend fun canReadIssues(candidate: Account) =
        send(request("issues", mapOf("per_page" to "1", "state" to "all"), account = candidate))

    suspend fun issue(number: Int): Issue = fetch(request("issues/$number"))

    suspend fun comments(number: Int): List<IssueComment> = pages("issues/$number/comments")

    suspend fun createIssue(title: String, body: String, labels: List<String>): Issue {
        val json = buildJsonObject {
            put("title", title)
            put("body", body)
            put("labels", labels.toJson())
        }
        return fetch(request("issues", method = "POST", body = json))
    }

    suspend fun comment(number: Int, body: String): IssueComment {
        val json = buildJsonObject { put("body", body) }
        return fetch(request("issues/$number/comments", method = "POST", body = json))
    }

    suspend fun setOpen(number: Int, open: Boolean, completed: Boolean = true): Issue {
        val json = buildJsonObject {
            put("state", if (open) "open" else "closed")
            put("state_reason", if (open) "reopened" else if (completed) "completed" else "not_planned")
        }
        return fetch(request("issues/$number", method = "PATCH", body = json))
    }

    suspend fun addLabels(number: Int, labels: List<String>) {
        val json = buildJsonObject { put("labels", labels.toJson()) }
        send(request("issues/$number/labels", method = "POST", body = json))
    }

    suspend fun removeLabel(number: Int, label: String) {
        // 404: the label was not there any more.
        send(request("issues/$number/labels/$label", method = "DELETE"), accept = setOf(404))
    }

    /**
     * Gives the report to its author, which wakes the automatic task up. A task can listen to
     * labels too, but it would start once for each label a report receives.
     */
    suspend fun assign(number: Int) =
        send(request("issues/$number/assignees", method = "POST", body = me()))

    suspend fun unassign(number: Int) =
        send(request("issues/$number/assignees", method = "DELETE", body = me()))

    private fun me() = buildJsonObject { put("assignees", listOf(account()?.login.orEmpty()).toJson()) }

    private fun List<String>.toJson() = JsonArray(map { JsonPrimitive(it) })

    private fun request(
        path: String,
        query: Map<String, String> = emptyMap(),
        accept: String = JSON,
        method: String = "GET",
        body: JsonObject? = null,
        account: Account? = null,
    ): Request {
        val who = account ?: this.account() ?: throw GitHubException(401, false, "No account")
        val url = base.newBuilder()
            .addPathSegments("repos/${who.repo}")
            .apply {
                if (path.isNotEmpty()) addPathSegments(path)
                query.forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${who.token}")
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Sidetrip")
            .method(method, body?.toString()?.toRequestBody(MEDIA_JSON))
            .build()
    }

    /**
     * Sends [request] and gives the answer to [read], always away from the main thread: even
     * closing an answer can touch the network, and Android stops an app that does so there.
     */
    private suspend fun <T> call(request: Request, accept: Set<Int> = emptySet(), read: suspend (Response) -> T): T =
        withContext(Dispatchers.IO) {
            http.newCall(request).await().use { response ->
                if (!response.isSuccessful && response.code !in accept) {
                    val limited = response.header("x-ratelimit-remaining") == "0" || response.code == 429
                    val what = "${request.method} ${request.url.encodedPath}"
                    throw GitHubException(response.code, limited, "GitHub answered ${response.code} to $what")
                }
                read(response)
            }
        }

    private suspend inline fun <reified T> fetch(request: Request): T = call(request) { it.decode<T>() }

    private suspend fun send(request: Request, accept: Set<Int> = emptySet()) = call(request, accept) { }

    private suspend inline fun <reified T> pages(path: String, query: Map<String, String> = emptyMap()): List<T> {
        val all = mutableListOf<T>()
        for (page in 1..MAX_PAGES) {
            val batch: List<T> = fetch(request(path, query + mapOf("per_page" to "$PER_PAGE", "page" to "$page")))
            all += batch
            if (batch.size < PER_PAGE) break
        }
        return all
    }

    private inline fun <reified T> Response.decode(): T = AppJson.decodeFromString(body.string())

    private companion object {
        const val JSON = "application/vnd.github+json"
        const val RAW = "application/vnd.github.raw+json"
        const val BINARY = "application/octet-stream"
        const val PER_PAGE = 100
        const val MAX_PAGES = 10
        val MEDIA_JSON = "application/json".toMediaType()
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, unused, _ -> unused.close() }
        }
    })
}

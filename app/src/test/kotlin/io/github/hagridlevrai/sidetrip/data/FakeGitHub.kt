package io.github.hagridlevrai.sidetrip.data

import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer

/** Enough of GitHub to talk to: files by path, issues and comments, all in memory. */
class FakeGitHub : AutoCloseable {
    val server = MockWebServer()
    val files = sortedMapOf<String, ByteArray>()
    val branches = mutableMapOf("main" to mutableMapOf<String, ByteArray>())
    /** Files of the releases, by id. */
    val assets = mutableMapOf<Long, ByteArray>()
    val issues = sortedMapOf<Int, JsonObject>()
    val comments = mutableMapOf<Int, MutableList<JsonObject>>()

    /** `METHOD path`, in order. */
    val calls = mutableListOf<String>()

    /** Answers given instead of the normal ones, by `METHOD path`. */
    val failures = mutableMapOf<String, MockResponse>()
    private var minute = 0
    private var nextId = 100L

    val account = Account("me/apk-store", "secret", "me")
    val api by lazy { GitHubApi(OkHttpClient(), server.url("/")) { account } }

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        server.start()
    }

    override fun close() = server.close()

    fun publish(id: String, manifest: String, vararg versions: Long, icon: Boolean = true) {
        files["apps/$id/app.json"] = manifest.toByteArray()
        versions.forEach { files["apps/$id/$it.apk"] = "apk $id $it".toByteArray() }
        if (icon) files["apps/$id/icon.png"] = "icon $id".toByteArray()
    }

    fun now(): String = "2026-12-26T10:%02d:00Z".format(minute++)

    fun addIssue(number: Int, body: String, vararg labels: String) {
        val at = now()
        issues[number] = buildJsonObject {
            put("number", number)
            put("title", "Retour $number")
            put("body", body)
            put("state", "open")
            put("labels", labels(labels.toList()))
            put("assignees", JsonArray(emptyList()))
            put("comments", 0)
            put("created_at", at)
            put("updated_at", at)
        }
    }

    fun change(number: Int, vararg fields: Pair<String, JsonElement>) {
        issues[number] = JsonObject(issues.getValue(number) + fields + ("updated_at" to JsonPrimitive(now())))
    }

    fun addComment(number: Int, body: String): JsonObject {
        val comment = buildJsonObject {
            put("id", nextId++)
            put("body", body)
            put("created_at", now())
        }
        comments.getOrPut(number) { mutableListOf() } += comment
        change(number, "comments" to JsonPrimitive(comments.getValue(number).size))
        return comment
    }

    fun labels(names: List<String>) = JsonArray(names.map { buildJsonObject { put("name", it) } })

    fun labelsOf(number: Int): List<String> =
        issues.getValue(number).getValue("labels").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }

    fun isAssigned(number: Int): Boolean = issues.getValue(number).getValue("assignees").jsonArray.isNotEmpty()

    private fun sha(bytes: ByteArray) = bytes.contentHashCode().toUInt().toString(16)

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.removePrefix("/repos/me/apk-store").removePrefix("/")
        val call = "${request.method} $path"
        synchronized(calls) { calls += call }
        failures[call]?.let { return it }
        if (request.headers["Authorization"] != "Bearer secret") return json(401, "{}")
        val body = request.body?.utf8()?.takeIf { it.isNotEmpty() }?.let { AppJson.parseToJsonElement(it).jsonObject }
        val parts = path.split('/')
        return when {
            path == "user" -> json(200, """{"login":"me"}""")
            path.isEmpty() -> json(200, """{"full_name":"me/apk-store","private":true,"default_branch":"main"}""")
            path.startsWith("git/trees/") -> tree(request.headers["If-None-Match"])
            path.startsWith("git/blobs/") -> files.values.firstOrNull { sha(it) == parts.last() }?.let(::raw) ?: json(404, "{}")
            path.startsWith("releases/assets/") && request.headers["Accept"] == "application/octet-stream" ->
                assets[parts.last().toLong()]?.let(::raw) ?: json(404, "{}")
            path.startsWith("git/ref/heads/") -> json(200, """{"object":{"sha":"head"}}""")
            path == "git/refs" -> {
                branches[body!!.text("ref").substringAfterLast('/')] = mutableMapOf()
                json(201, "{}")
            }
            path.startsWith("contents/") && request.method == "PUT" -> {
                val branch = branches[body!!.text("branch")] ?: return json(404, "{}")
                branch[path.removePrefix("contents/")] = Base64.getDecoder().decode(body.text("content"))
                json(201, "{}")
            }
            path.startsWith("contents/") ->
                branches[request.url.queryParameter("ref")]?.get(path.removePrefix("contents/"))?.let(::raw) ?: json(404, "{}")
            path == "issues" && request.method == "POST" -> {
                val number = (issues.keys.maxOrNull() ?: 0) + 1
                addIssue(number, body!!.text("body"), *body.getValue("labels").jsonArray.map { it.jsonPrimitive.content }.toTypedArray())
                change(number, "title" to body.getValue("title"))
                json(201, issues.getValue(number).toString())
            }
            path == "issues" -> {
                val since = request.url.queryParameter("since").orEmpty()
                val found = issues.values.filter { it.text("updated_at") >= since }.sortedBy { it.text("updated_at") }
                val size = request.url.queryParameter("per_page")!!.toInt()
                val page = request.url.queryParameter("page")?.toInt() ?: 1
                json(200, JsonArray(found.drop((page - 1) * size).take(size)).toString())
            }
            parts.size >= 2 && parts[0] == "issues" -> issue(request.method, parts, body)
            else -> json(404, "{}")
        }
    }

    private fun issue(method: String, parts: List<String>, body: JsonObject?): MockResponse {
        val number = parts[1].toInt()
        if (number !in issues) return json(404, "{}")
        return when {
            parts.size == 2 && method == "PATCH" -> {
                change(number, "state" to body!!.getValue("state"))
                json(200, issues.getValue(number).toString())
            }
            parts.size == 2 -> json(200, issues.getValue(number).toString())
            parts[2] == "assignees" -> {
                val people = body!!.getValue("assignees").jsonArray.map { buildJsonObject { put("login", it) } }
                change(number, "assignees" to JsonArray(if (method == "POST") people else emptyList()))
                json(201, issues.getValue(number).toString())
            }
            parts[2] == "comments" && method == "POST" -> json(201, addComment(number, body!!.text("body")).toString())
            parts[2] == "comments" -> json(200, JsonArray(comments[number].orEmpty()).toString())
            method == "POST" -> {
                val added = body!!.getValue("labels").jsonArray.map { it.jsonPrimitive.content }
                change(number, "labels" to labels((labelsOf(number) + added).distinct()))
                json(200, "[]")
            }
            method == "DELETE" && parts[3] in labelsOf(number) -> {
                change(number, "labels" to labels(labelsOf(number) - parts[3]))
                json(200, "[]")
            }
            else -> json(404, "{}")
        }
    }

    private fun tree(known: String?): MockResponse {
        if (files.isEmpty()) return json(409, """{"message":"Git Repository is empty."}""")
        val etag = "\"${files.entries.joinToString { "${it.key}:${sha(it.value)}" }.hashCode()}\""
        if (known == etag) return MockResponse.Builder().code(304).build()
        val entries = files.map { (path, bytes) -> """{"path":"$path","type":"blob","sha":"${sha(bytes)}","size":${bytes.size}}""" }
        return MockResponse.Builder().code(200).addHeader("ETag", etag).body("""{"tree":[${entries.joinToString()}]}""").build()
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun raw(bytes: ByteArray) = MockResponse.Builder().code(200).body(Buffer().write(bytes)).build()

    private fun json(code: Int, text: String) = MockResponse.Builder().code(code).body(text).build()
}

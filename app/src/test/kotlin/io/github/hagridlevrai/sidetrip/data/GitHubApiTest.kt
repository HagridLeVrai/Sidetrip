package io.github.hagridlevrai.sidetrip.data

import java.io.File
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubApiTest {
    private val gitHub = FakeGitHub()

    @After
    fun stop() = gitHub.close()

    private fun problem(code: Int, vararg headers: Pair<String, String>): Problem {
        gitHub.failures["GET "] = MockResponse.Builder().code(code).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.build()
        val error = assertThrows(GitHubException::class.java) { kotlinx.coroutines.runBlocking { gitHub.api.repository() } }
        return error.toProblem()
    }

    @Test
    fun `answers become problems the tester can act on`() {
        assertEquals(Problem.BAD_TOKEN, problem(401))
        assertEquals(Problem.NO_ACCESS, problem(404))
        assertEquals(Problem.NO_ACCESS, problem(403))
        assertEquals(Problem.BUSY, problem(403, "x-ratelimit-remaining" to "0"))
        assertEquals(Problem.BUSY, problem(429))
        assertEquals(Problem.UNKNOWN, problem(500))
    }

    @Test
    fun `the token does not follow a redirect to another host`() = runTest {
        MockWebServer().use { other ->
            other.enqueue(MockResponse.Builder().code(200).body("apk").build())
            other.start()
            val elsewhere = other.url("/file").newBuilder().host("127.0.0.1").build()
            gitHub.failures["GET git/blobs/abc"] = MockResponse.Builder().code(302).addHeader("Location", elsewhere).build()
            val target = File.createTempFile("sidetrip", ".apk")
            gitHub.api.download(ApkBlob("abc", 3), target) { _, _ -> }
            assertEquals("apk", target.readText())
            assertNull(other.takeRequest().headers["Authorization"])
            target.delete()
        }
    }

    @Test
    fun `an APK too big for git comes from the releases`() = runTest {
        gitHub.assets[7] = "big apk".toByteArray()
        val target = File.createTempFile("sidetrip", ".apk")
        gitHub.api.download(ApkBlob("asset-7", 7, asset = 7), target) { _, _ -> }
        assertEquals("big apk", target.readText())
        assertEquals("GET releases/assets/7", gitHub.calls.last())
        target.delete()
    }

    @Test
    fun `progress reaches the size of the file`() = runTest {
        gitHub.files["apps/a/1.apk"] = ByteArray(200_000) { it.toByte() }
        val entry = gitHub.api.tree("main", null)!!.entries.single()
        val target = File.createTempFile("sidetrip", ".apk")
        var last = 0L to 0L
        gitHub.api.download(ApkBlob(entry.sha, entry.size), target) { done, total -> last = done to total }
        assertEquals(200_000L to 200_000L, last)
        assertEquals(200_000L, target.length())
        target.delete()
    }

    @Test
    fun `long lists are read to the end`() = runTest {
        repeat(130) { gitHub.addIssue(it + 1, "texte") }
        assertEquals(130, gitHub.api.issues(null).size)
    }
}

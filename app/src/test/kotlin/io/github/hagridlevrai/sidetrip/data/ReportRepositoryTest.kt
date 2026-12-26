package io.github.hagridlevrai.sidetrip.data

import android.app.Application
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs with Robolectric for Android's Base64. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ReportRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val gitHub = FakeGitHub()
    private val context = ReportContext("Rebond", "0.6.0", 6, device = "Pixel 8", android = "Android 16")

    @After
    fun stop() = gitHub.close()

    private fun reports() = ReportRepository(gitHub.api, File(folder.root, "reports")) { "me/apk-store" }

    private fun report(autoFix: Boolean, capture: ByteArray? = null) =
        NewReport(app = null, text = "La balle reste à gauche", kind = ReportKind.BUG, capture = capture, autoFix = autoFix, context = context)

    @Test
    fun `the picture leaves first and the automatic task is woken last`() = runTest {
        val picture = byteArrayOf(1, 2, 3)
        val sent = reports().send(report(autoFix = true, capture = picture))
        val path = gitHub.branches.getValue("feedback").keys.single()
        assertTrue(path.matches(Regex("""feedback/\d{4}-\d\d-\d\d/[0-9a-f]{8}\.jpg""")))
        assertArrayEquals(picture, gitHub.branches.getValue("feedback").getValue(path))
        assertEquals(listOf(path), sent.messages.single().captures)
        assertEquals(listOf("bug"), gitHub.labelsOf(sent.number))
        assertEquals(listOf("POST issues", "POST issues/1/assignees"), gitHub.calls.takeLast(2))
        assertEquals(ReportStatus.SENT, sent.status)
        assertTrue(sent.automatic)
    }

    @Test
    fun `a question is announced once, then answered`() = runTest {
        val reports = reports()
        reports.send(report(autoFix = true))
        assertEquals(emptyList<ReportNews>(), reports.sync())
        gitHub.addComment(1, """Tu parles de quelle balle ? <!-- sidetrip {"from":"claude","choices":["La blanche","La rouge"]} -->""")
        gitHub.change(1, "labels" to gitHub.labels(listOf("bug", "question")))
        val news = reports.sync().single().report
        assertEquals(ReportStatus.QUESTION, news.status)
        assertEquals(listOf("La blanche", "La rouge"), news.question?.choices)
        assertEquals(emptyList<ReportNews>(), reports.sync())
        assertEquals("already announced, even after a restart", emptyList<ReportNews>(), reports().sync())

        gitHub.calls.clear()
        reports.reply(1, "La blanche")
        assertEquals(listOf("bug"), gitHub.labelsOf(1))
        // Taken off and given back: that is what wakes the task.
        assertEquals(
            listOf("POST issues/1/comments", "DELETE issues/1/labels/question", "DELETE issues/1/assignees", "POST issues/1/assignees"),
            gitHub.calls.filterNot { it.startsWith("GET") },
        )
        assertEquals(Author.TESTER, reports.report(1)!!.messages.last().author)
    }

    @Test
    fun `without the automatic task, an answer wakes nobody`() = runTest {
        val reports = reports()
        reports.send(report(autoFix = false))
        gitHub.calls.clear()
        reports.reply(1, "Un détail de plus")
        assertEquals(listOf("POST issues/1/comments"), gitHub.calls.filterNot { it.startsWith("GET") })
        reports.relaunch(1)
        assertTrue(gitHub.isAssigned(1))
        assertTrue(reports.report(1)!!.automatic)
    }

    @Test
    fun `a report that could not wake the task is still sent`() = runTest {
        gitHub.failures["POST issues/1/assignees"] = MockResponse.Builder().code(500).build()
        val sent = reports().send(report(autoFix = true))
        assertEquals(1, gitHub.issues.size)
        assertFalse(sent.automatic)
    }

    @Test
    fun `a fix is confirmed or sent back`() = runTest {
        val reports = reports()
        reports.send(report(autoFix = true))
        gitHub.addComment(1, """Corrigé <!-- sidetrip {"from":"claude","release":7} -->""")
        gitHub.change(1, "labels" to gitHub.labels(listOf("bug", "to-validate")))
        val news = reports.sync().single().report
        assertEquals(7L, news.fixedIn)
        reports.stillBroken(1, "Toujours pareil")
        assertEquals(ReportStatus.SENT, reports.report(1)!!.status)
        gitHub.change(1, "labels" to gitHub.labels(listOf("bug", "to-validate")))
        assertEquals("the same fix again is worth a new look", 1, reports.sync().size)
        reports.confirmFixed(1, "C'est réglé")
        assertEquals(ReportStatus.DONE, reports.report(1)!!.status)
        assertEquals("closed", gitHub.issues.getValue(1).getValue("state").let { (it as JsonPrimitive).content })
    }
}

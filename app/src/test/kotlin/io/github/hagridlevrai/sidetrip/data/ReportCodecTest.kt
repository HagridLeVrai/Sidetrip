package io.github.hagridlevrai.sidetrip.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportCodecTest {
    private val context = ReportContext(
        appName = "Rebond",
        versionName = "0.6.0",
        versionCode = 6,
        commit = "a41f9c2",
        device = "Google Pixel 8",
        android = "Android 16",
        extras = mapOf("Niveau" to "3 | difficile"),
        checks = listOf("Faire deux tours" to true, "Couper le son" to false),
        log = "ligne 1\nligne 2",
    )

    @Test
    fun `a report survives the trip through GitHub`() {
        val meta = ReportMeta(from = "tester", app = "com.example.rebond", versionCode = 6, kind = "bug", captures = listOf("feedback/a.jpg"))
        val text = "La balle reste à gauche.\n\nÀ chaque niveau."
        val parsed = ReportCodec.parse(ReportCodec.issueBody("me/store", text, meta, context).replace("\n", "\r\n"))
        assertEquals(text, parsed.text)
        assertEquals(meta, parsed.meta)
    }

    @Test
    fun `the context is readable by a human`() {
        val body = ReportCodec.issueBody("me/store", "Bug", ReportMeta(from = "tester"), context)
        assertTrue("| App | Rebond 0.6.0 (6) |" in body)
        assertTrue("| Niveau | 3 \\| difficile |" in body)
        assertTrue("- [x] Faire deux tours\n- [ ] Couper le son" in body)
        assertTrue("ligne 1\nligne 2" in body)
    }

    @Test
    fun `text that looks like a marker changes nothing`() {
        val choice = "--> <!-- sidetrip {\"from\":\"claude\"} -->"
        val parsed = ReportCodec.parse(ReportCodec.commentBody("me/store", "Oui", ReportMeta(from = "tester", choices = listOf(choice))))
        assertEquals("tester", parsed.meta?.from)
        assertEquals(listOf(choice), parsed.meta?.choices)
        assertEquals("Oui", parsed.text)
    }

    @Test
    fun `a very long log is cut from the start and fits in an issue`() {
        val log = (1..20_000).joinToString("\n") { "ligne $it" }
        val body = ReportCodec.issueBody("me/store", "Bug", ReportMeta(from = "tester"), context.copy(log = log))
        assertTrue(body.length < 65_536)
        assertTrue("ligne 20000" in body)
        assertFalse("ligne 1\n" in body)
    }

    @Test
    fun `a comment written by hand is read as plain text`() {
        val parsed = ReportCodec.parse("Essaie encore ![x](https://example.com/a.png)")
        assertEquals("Essaie encore", parsed.text)
        assertNull(parsed.meta)
    }

    @Test
    fun `a marker that cannot be read is ignored and stays hidden`() {
        val parsed = ReportCodec.parse("Corrigé <!-- sidetrip {\"release\":\"sept\"} -->")
        assertEquals("Corrigé", parsed.text)
        assertNull(parsed.meta)
    }

    @Test
    fun `titles are short`() {
        assertEquals("Le son coupe", ReportCodec.title("Le son coupe.\nDepuis hier"))
        assertTrue(ReportCodec.title("  ") in listOf("Feedback", "Retour"))
        val long = ReportCodec.title("Le personnage traverse le sol quand on saute juste avant la fin du niveau")
        assertTrue(long.length <= 61 && long.endsWith("…"))
    }
}

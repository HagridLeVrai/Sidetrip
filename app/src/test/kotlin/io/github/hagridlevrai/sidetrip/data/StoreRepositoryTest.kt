package io.github.hagridlevrai.sidetrip.data

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoreRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val gitHub = FakeGitHub()
    private val installed = mutableMapOf<String, InstalledApp>()

    @After
    fun stop() = gitHub.close()

    private fun store(sdk: Int = 34) = StoreRepository(gitHub.api, File(folder.root, "store"), { installed[it] }, sdk)

    private fun manifest(id: String, vararg versions: Long, extra: String = "") = """
        {"schema":1,"id":"$id","name":"${id.uppercase()}","later":{"unknown":true},"releases":[
        ${versions.joinToString { """{"versionCode":$it,"versionName":"0.$it","apk":"$it.apk"$extra}""" }}]}
    """.trimIndent()

    @Test
    fun `an empty repository is an empty catalogue`() = runTest {
        val store = store()
        assertEquals(emptyList<NewRelease>(), store.sync())
        assertEquals(emptyList<StoreApp>(), store.apps.value)
    }

    @Test
    fun `apps are read with their icon and announced once`() = runTest {
        gitHub.publish("a", manifest("a", 1, 2), 1, 2)
        val store = store()
        assertEquals(listOf(2L), store.sync().map { it.release.versionCode })
        assertEquals("icon a", store.app("a")?.icon?.readText())
        assertEquals(AppStatus.New, store.app("a")?.status)
        assertEquals(emptyList<NewRelease>(), store.sync())
    }

    @Test
    fun `nothing is downloaded again when nothing changed`() = runTest {
        gitHub.publish("a", manifest("a", 1), 1)
        store().sync()
        gitHub.calls.clear()
        val store = store()
        store.sync()
        assertEquals(listOf("GET ", "GET git/trees/main"), gitHub.calls)
        assertNotNull(store.app("a"))
    }

    @Test
    fun `the status follows what is installed`() = runTest {
        gitHub.publish("a", manifest("a", 1, 2, extra = ""","certSha256":"AA:BB""""), 1, 2)
        val store = store()
        installed["a"] = InstalledApp(1, "0.1", setOf("aabb"))
        store.sync()
        assertTrue(store.app("a")!!.status is AppStatus.Update)
        installed["a"] = InstalledApp(2, "0.2", setOf("aabb"))
        store.refreshInstalled()
        assertTrue(store.app("a")!!.status is AppStatus.UpToDate)
        installed["a"] = InstalledApp(2, "0.2", setOf("ffff"))
        store.refreshInstalled()
        assertTrue(store.app("a")!!.status is AppStatus.OtherSignature)
    }

    @Test
    fun `a version the phone cannot run or that was removed is not offered`() = runTest {
        gitHub.publish("a", manifest("a", 1, 2), 2)
        gitHub.publish("b", manifest("b", 1, extra = ""","minSdk":36"""), 1)
        val store = store(sdk = 34)
        store.sync()
        assertEquals(listOf(2L), store.app("a")!!.releases.map { it.versionCode })
        assertFalse(store.app("b")!!.toInstall)
    }

    @Test
    fun `an APK too big for git is offered from the releases`() = runTest {
        gitHub.publish("a", manifest("a", 1, extra = ""","asset":7,"size":265000000"""))
        val store = store()
        assertEquals(listOf(1L), store.sync().map { it.release.versionCode })
        assertEquals(ApkBlob("asset-7", 265_000_000, asset = 7), store.app("a")!!.entry.apks[1])
    }

    @Test
    fun `what an older app could not read is read again after its update`() = runTest {
        gitHub.publish("a", manifest("a", 1, extra = ""","asset":7"""))
        store().sync()
        val cache = File(folder.root, "store/catalogue.json")
        cache.writeText(cache.readText().replace(""","asset":7""", "").replace(Regex(""""apks":\{[^}]*\}\}"""), """"apks":{}""").replace(Regex(""","format":\d+"""), ""))
        val store = store()
        assertEquals("A", store.app("a")?.name)
        assertFalse(store.app("a")!!.toInstall)
        store.sync()
        assertTrue(store.app("a")!!.toInstall)
    }

    @Test
    fun `a broken file does not hide the other apps`() = runTest {
        gitHub.publish("a", manifest("a", 1), 1)
        gitHub.publish("b", "{ oops", 1)
        val store = store()
        store.sync()
        assertEquals(listOf("a"), store.apps.value.map { it.id })
    }

    @Test
    fun `an app taken out of the repository disappears`() = runTest {
        gitHub.publish("a", manifest("a", 1), 1)
        gitHub.publish("b", manifest("b", 1), 1)
        val store = store()
        store.sync()
        gitHub.files.keys.removeAll { it.startsWith("apps/b/") }
        store.sync()
        assertEquals(listOf("a"), store.apps.value.map { it.id })
    }
}

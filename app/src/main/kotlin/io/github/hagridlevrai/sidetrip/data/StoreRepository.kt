package io.github.hagridlevrai.sidetrip.data

import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Where the installed apps are read from; the system in real life, a map in tests. */
fun interface InstalledApps {
    fun find(id: String): InstalledApp?
}

data class NewRelease(val appId: String, val appName: String, val release: Release)

/** The catalogue: reads the store repository, keeps it on the phone, compares it with what is installed. */
class StoreRepository(
    private val api: GitHubApi,
    private val dir: File,
    private val installedApps: InstalledApps,
    private val sdk: Int = Build.VERSION.SDK_INT,
) {
    @Serializable
    private data class Cache(
        val branch: String = "main",
        val etag: String? = null,
        val entries: List<StoreEntry> = emptyList(),
        /** Newest version already announced, per app. */
        val announced: Map<String, Long> = emptyMap(),
        /** What the app knew how to read in a manifest when it wrote this. */
        val format: Int = 0,
    )

    private val cacheFile = File(dir, "catalogue.json")
    private val iconDir = File(dir, "icons")
    private var cache = readCache()

    private val _apps = MutableStateFlow(build(cache.entries))
    val apps: StateFlow<List<StoreApp>> = _apps.asStateFlow()

    fun app(id: String): StoreApp? = _apps.value.firstOrNull { it.id == id }

    /** To call when an app has been installed or removed. */
    fun refreshInstalled() {
        _apps.value = build(cache.entries)
    }

    /** Reads the repository again and returns the versions seen for the first time. */
    suspend fun sync(): List<NewRelease> {
        val branch = api.repository().defaultBranch
        val etag = cache.etag.takeIf { cache.branch == branch }
        val tree = api.tree(branch, etag)
        if (tree != null) {
            val entries = readEntries(tree.entries)
            save(cache.copy(branch = branch, etag = tree.etag, entries = entries))
        }
        refreshInstalled()
        return announce()
    }

    fun clear() {
        dir.deleteRecursively()
        cache = Cache()
        _apps.value = emptyList()
    }

    private suspend fun readEntries(files: List<TreeEntry>): List<StoreEntry> {
        val byPath = files.filter { it.type == "blob" }.associateBy { it.path }
        val known = cache.entries.associateBy { it.manifestSha }
        return byPath.values.mapNotNull { file ->
            val folder = MANIFEST.matchEntire(file.path)?.groupValues?.get(1) ?: return@mapNotNull null
            val manifest = known[file.sha]?.manifest ?: parse(api.blob(file.sha)) ?: return@mapNotNull null
            val icon = ICON_NAMES.firstNotNullOfOrNull { byPath["apps/$folder/$it"] }
            if (icon != null) fetchIcon(icon.sha)
            StoreEntry(
                manifest = manifest,
                manifestSha = file.sha,
                iconSha = icon?.sha,
                apks = manifest.releases.mapNotNull { release ->
                    val blob = byPath["apps/$folder/${release.apk}"]?.let { ApkBlob(it.sha, it.size) }
                        ?: release.asset?.let { ApkBlob("asset-$it", release.size, it) }
                    blob?.let { release.versionCode to it }
                }.toMap(),
            )
        }
    }

    /** One broken file must not hide the other apps. */
    private fun parse(bytes: ByteArray): AppManifest? =
        runCatching { AppJson.decodeFromString<AppManifest>(bytes.decodeToString()) }.getOrNull()

    private suspend fun fetchIcon(sha: String) {
        val file = File(iconDir, sha)
        if (file.exists()) return
        val bytes = api.blob(sha)
        withContext(Dispatchers.IO) {
            iconDir.mkdirs()
            file.writeBytes(bytes)
        }
    }

    private suspend fun announce(): List<NewRelease> {
        val fresh = _apps.value.mapNotNull { app ->
            val release = app.latest ?: return@mapNotNull null
            val seen = cache.announced[app.id] ?: 0
            if (app.toInstall && release.versionCode > seen) NewRelease(app.id, app.name, release) else null
        }
        val announced = _apps.value.mapNotNull { app -> app.latest?.let { app.id to it.versionCode } }.toMap()
        if (announced != cache.announced) save(cache.copy(announced = announced))
        return fresh
    }

    private fun build(entries: List<StoreEntry>): List<StoreApp> =
        entries.map { entry ->
            StoreApp(
                entry = entry,
                installed = installedApps.find(entry.manifest.id),
                icon = entry.iconSha?.let { File(iconDir, it) }?.takeIf { it.exists() },
                sdk = sdk,
            )
        }.sortedWith(compareByDescending<StoreApp> { it.latest?.publishedAt.orEmpty() }.thenBy { it.name.lowercase() })

    private suspend fun save(next: Cache) {
        cache = next
        withContext(Dispatchers.IO) { cacheFile.writeAtomically(AppJson.encodeToString(next)) }
    }

    private fun readCache(): Cache {
        val kept = runCatching { AppJson.decodeFromString<Cache>(cacheFile.readText()) }.getOrDefault(Cache())
        if (kept.format == FORMAT) return kept
        // An older app left out what it did not know: everything stays on screen, and is read again at the next sync.
        return kept.copy(etag = null, entries = kept.entries.map { it.copy(manifestSha = "") }, format = FORMAT)
    }

    private companion object {
        /** To raise when [Release] or [AppManifest] gains a field. */
        const val FORMAT = 1
        val MANIFEST = Regex("""apps/([^/]+)/app\.json""")
        val ICON_NAMES = listOf("icon.png", "icon.webp")
    }
}

/** Never leaves a half-written file behind if the phone switches off. */
internal fun File.writeAtomically(text: String) {
    parentFile?.mkdirs()
    val temp = File(parentFile, "$name.tmp")
    temp.writeText(text)
    if (!temp.renameTo(this)) {
        writeText(text)
        temp.delete()
    }
}

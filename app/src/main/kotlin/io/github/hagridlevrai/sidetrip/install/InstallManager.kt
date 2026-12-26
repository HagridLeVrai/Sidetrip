package io.github.hagridlevrai.sidetrip.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import io.github.hagridlevrai.sidetrip.data.ApkBlob
import io.github.hagridlevrai.sidetrip.data.GitHubApi
import io.github.hagridlevrai.sidetrip.data.InstalledApp
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.Release
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.data.StoreRepository
import io.github.hagridlevrai.sidetrip.data.normalizedHash
import io.github.hagridlevrai.sidetrip.data.toProblem
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface InstallState {
    data object Queued : InstallState

    data class Downloading(val done: Long, val total: Long) : InstallState {
        val progress: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    /** Handed over to Android, which may be asking for a confirmation. */
    data object Installing : InstallState

    data class Failed(val reason: InstallError) : InstallState
}

enum class InstallError { OFFLINE, NO_ACCESS, CORRUPTED, OTHER_SIGNATURE, OLDER, NO_SPACE, BLOCKED, INCOMPATIBLE, UNKNOWN }

/**
 * Downloads an APK, checks it and hands it to Android.
 *
 * Android asks for a confirmation the first time; later versions of the same app go through
 * silently when the phone allows it (Android 12 and later).
 */
class InstallManager(
    private val context: Context,
    private val api: GitHubApi,
    private val store: StoreRepository,
) {
    private val _states = MutableStateFlow<Map<String, InstallState>>(emptyMap())
    val states: StateFlow<Map<String, InstallState>> = _states.asStateFlow()

    private val answers = ConcurrentHashMap<String, CompletableDeferred<InstallError?>>()
    private val jobs = ConcurrentHashMap<String, Job>()

    private val afterRemoval = ConcurrentHashMap<String, Long>()

    /** Given up while waiting in the queue. */
    private val cancelled: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val apkDir = File(context.cacheDir, "apk")

    val canInstall: Boolean get() = context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(): Intent =
        Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    fun enqueue(app: StoreApp, release: Release) {
        val busy = _states.value[app.id]
        if (busy != null && busy !is InstallState.Failed) return
        cancelled -= app.id
        set(app.id, InstallState.Queued)
        InstallWorker.enqueue(context, app.id, release.versionCode)
    }

    /** Remembered while the tester removes the version in place; forgotten if Sidetrip is closed. */
    fun installAfterRemoval(appId: String, versionCode: Long) {
        afterRemoval[appId] = versionCode
    }

    /** To call when an app has left the phone. */
    fun removed(appId: String) {
        val versionCode = afterRemoval.remove(appId) ?: return
        val app = store.app(appId) ?: return
        app.releases.firstOrNull { it.versionCode == versionCode }?.let { enqueue(app, it) }
    }

    fun cancel(appId: String) {
        cancelled += appId
        jobs[appId]?.cancel()
        set(appId, null)
    }

    fun dismiss(appId: String) {
        if (_states.value[appId] is InstallState.Failed) set(appId, null)
    }

    /** Runs in [InstallWorker] so that it survives the app going to the background. */
    suspend fun perform(appId: String, versionCode: Long) {
        if (cancelled.remove(appId)) return
        val app = store.app(appId)
        val release = app?.releases?.firstOrNull { it.versionCode == versionCode }
        val blob = app?.entry?.apks?.get(versionCode)
        // Already there: updating Sidetrip stops it in the middle of this work, which starts again afterwards.
        val done = app?.installed?.versionCode == versionCode && !app.conflictsWithInstalled
        if (app == null || release == null || blob == null || done) {
            set(appId, null)
            return
        }
        // A job of its own: giving one app up must not stop the queue.
        supervisorScope {
            val job = launch { run(app, release, blob) }
            jobs[appId] = job
            job.join()
            jobs -= appId
        }
        cancelled -= appId
    }

    private suspend fun run(app: StoreApp, release: Release, blob: ApkBlob) {
        try {
            val apk = fetch(app, release, blob)
            set(app.id, InstallState.Installing)
            val error = install(app, apk)
            if (error == null) apk.delete()
            store.refreshInstalled()
            set(app.id, error?.let(InstallState::Failed))
        } catch (e: CancellationException) {
            answers -= app.id
            set(app.id, null)
            throw e
        } catch (e: InstallException) {
            set(app.id, InstallState.Failed(e.error))
        } catch (e: IOException) {
            set(app.id, InstallState.Failed(e.toInstallError()))
        }
    }

    /** Called by [InstallReceiver] with Android's final word; null means installed or given up. */
    internal fun finished(appId: String, error: InstallError?) {
        store.refreshInstalled()
        answers.remove(appId)?.complete(error) ?: set(appId, error?.let(InstallState::Failed))
    }

    private suspend fun fetch(app: StoreApp, release: Release, blob: ApkBlob): File {
        apkDir.mkdirs()
        val file = File(apkDir, "${blob.sha}.apk")
        val expected = release.sha256?.normalizedHash()
        if (file.exists() && file.length() == blob.size && (expected == null || file.sha256() == expected)) return file

        // Leftovers of older downloads only waste space.
        apkDir.listFiles()?.filter { it != file && it.lastModified() < System.currentTimeMillis() - DAY }?.forEach { it.delete() }
        val part = File(apkDir, "${blob.sha}.part")
        set(app.id, InstallState.Downloading(0, blob.size))
        try {
            api.download(blob.sha, part, blob.size) { done, total ->
                set(app.id, InstallState.Downloading(done, total))
            }
            if (expected != null && part.sha256() != expected) throw InstallException(InstallError.CORRUPTED)
            part.renameTo(file)
        } finally {
            part.delete()
        }
        val info = context.packageManager.getPackageArchiveInfo(file.path, 0)
        if (info == null || info.packageName != app.id) {
            file.delete()
            throw InstallException(InstallError.CORRUPTED)
        }
        return file
    }

    private suspend fun install(app: StoreApp, apk: File): InstallError? {
        val answer = CompletableDeferred<InstallError?>()
        answers[app.id] = answer
        withContext(Dispatchers.IO) { commit(app.id, apk) }
        // Without an answer, the confirmation is still on screen: let the next app through.
        return withTimeoutOrNull(3.minutes) { answer.await() }
    }

    private fun commit(appId: String, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appId)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallReceiver::class.java)
                .setAction(InstallReceiver.ACTION_STATUS)
                .putExtra(InstallReceiver.EXTRA_APP, appId)
            // Android fills the result in, so this one has to be mutable.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
            session.commit(pending.intentSender)
        }
    }

    private fun set(appId: String, state: InstallState?) {
        _states.update { if (state == null) it - appId else it + (appId to state) }
    }

    private class InstallException(val error: InstallError) : IOException(error.name)

    private fun IOException.toInstallError(): InstallError = when (toProblem()) {
        Problem.OFFLINE -> InstallError.OFFLINE
        Problem.BAD_TOKEN, Problem.NO_ACCESS -> InstallError.NO_ACCESS
        else -> InstallError.UNKNOWN
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}

internal suspend fun File.sha256(): String = withContext(Dispatchers.IO) {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}

fun Context.launchIntent(appId: String): Intent? = packageManager.getLaunchIntentForPackage(appId)

fun uninstallIntent(appId: String): Intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$appId"))

fun appInfoIntent(appId: String): Intent =
    Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$appId"))

/** Reads the apps installed on the phone. */
fun Context.installedApp(id: String): InstalledApp? {
    val pm = packageManager
    return try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(id, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(id, PackageManager.GET_SIGNATURES)
        }
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        InstalledApp(
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            },
            versionName = info.versionName.orEmpty(),
            certSha256 = signatures.orEmpty().map { signature ->
                MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
            }.toSet(),
            updatedAt = info.lastUpdateTime,
        )
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

package io.github.hagridlevrai.sidetrip

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import androidx.core.content.ContextCompat
import io.github.hagridlevrai.sidetrip.background.Notifications
import io.github.hagridlevrai.sidetrip.background.SyncWorker
import io.github.hagridlevrai.sidetrip.data.Account
import io.github.hagridlevrai.sidetrip.data.GitHubApi
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.ReportRepository
import io.github.hagridlevrai.sidetrip.data.SettingsStore
import io.github.hagridlevrai.sidetrip.data.StoreRepository
import io.github.hagridlevrai.sidetrip.data.SyncEngine
import io.github.hagridlevrai.sidetrip.install.InstallManager
import io.github.hagridlevrai.sidetrip.install.PackageChangeReceiver
import io.github.hagridlevrai.sidetrip.install.installedApp
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

open class SidetripApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = createGraph()
        Notifications.createChannels(this)
        SyncWorker.schedule(this, graph.settings.current.syncMinutes)
        val packages = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, PackageChangeReceiver(), packages, ContextCompat.RECEIVER_EXPORTED)
    }

    protected open fun createGraph(): Graph = Graph(this, SettingsStore(this))
}

val Context.graph: Graph get() = (applicationContext as SidetripApp).graph

/** Everything the app shares, built once. */
class Graph(
    context: Context,
    val settings: SettingsStore,
    gitHub: HttpUrl = BuildConfig.GITHUB_API.toHttpUrl(),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** True while one of the app's screens is showing. */
    @Volatile
    var visible = false

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(5, 1, TimeUnit.MINUTES))
        .build()

    /** After a change of network, the open connections lead nowhere: waiting on them would last until the timeout. */
    private val networkChanges = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            http.connectionPool.evictAll()
            // Back online with the "no network" notice on screen: no need to touch it.
            if (visible && sync.status.value.problem == Problem.OFFLINE) scope.launch { sync.sync() }
        }

        override fun onLost(network: Network) = http.connectionPool.evictAll()
    }

    val api = GitHubApi(http, gitHub) { settings.current.account }
    val store = StoreRepository(api, File(context.filesDir, "store"), context::installedApp)
    val reports = ReportRepository(api, File(context.filesDir, "reports")) { settings.current.account?.repo }
    val sync = SyncEngine(store, reports)
    val installs = InstallManager(context, api, store)

    init {
        context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkChanges)
    }

    /** Switching repository starts from a clean slate. */
    fun connect(account: Account) {
        if (account.repo != settings.current.account?.repo) forget()
        settings.update { it.copy(account = account) }
    }

    fun disconnect() {
        settings.update { it.copy(account = null) }
        forget()
    }

    private fun forget() {
        store.clear()
        reports.clear()
        sync.reset()
    }
}

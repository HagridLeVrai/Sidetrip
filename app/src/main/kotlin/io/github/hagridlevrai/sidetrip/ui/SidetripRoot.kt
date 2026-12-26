package io.github.hagridlevrai.sidetrip.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import android.speech.RecognizerIntent
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.hagridlevrai.sidetrip.BuildConfig
import io.github.hagridlevrai.sidetrip.Graph
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.background.Notifications
import io.github.hagridlevrai.sidetrip.background.SyncWorker
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.Release
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.install.appInfoIntent
import io.github.hagridlevrai.sidetrip.install.launchIntent
import io.github.hagridlevrai.sidetrip.install.uninstallIntent
import io.github.hagridlevrai.sidetrip.ui.app.AppAction
import io.github.hagridlevrai.sidetrip.ui.app.AppScreen
import io.github.hagridlevrai.sidetrip.ui.app.AppScreenState
import io.github.hagridlevrai.sidetrip.ui.connect.ConnectScreen
import io.github.hagridlevrai.sidetrip.ui.connect.ConnectViewModel
import io.github.hagridlevrai.sidetrip.ui.connect.PermissionsScreen
import io.github.hagridlevrai.sidetrip.ui.home.HomeAction
import io.github.hagridlevrai.sidetrip.ui.home.HomeScreen
import io.github.hagridlevrai.sidetrip.ui.home.HomeState
import io.github.hagridlevrai.sidetrip.ui.report.EditorAction
import io.github.hagridlevrai.sidetrip.ui.report.EditorInput
import io.github.hagridlevrai.sidetrip.ui.report.EditorScreen
import io.github.hagridlevrai.sidetrip.ui.report.EditorViewModel
import io.github.hagridlevrai.sidetrip.ui.reports.ReportsScreen
import io.github.hagridlevrai.sidetrip.ui.settings.LicensesScreen
import io.github.hagridlevrai.sidetrip.ui.settings.SettingsAction
import io.github.hagridlevrai.sidetrip.ui.settings.SettingsScreen
import io.github.hagridlevrai.sidetrip.ui.settings.SettingsState
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadAction
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadScreen
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadState
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadViewModel
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Something outside the app asks for one of its screens. */
sealed interface Incoming {
    data class App(val id: String, val install: Boolean) : Incoming

    data class Thread(val number: Int) : Incoming

    data class Report(val input: EditorInput) : Incoming
}

@Serializable private data object HomeRoute

@Serializable private data object ReportsRoute

@Serializable private data object SettingsRoute

@Serializable private data object ConnectRoute

@Serializable private data object LicensesRoute

@Serializable private data class AppRoute(val id: String)

@Serializable private data class ThreadRoute(val number: Int)

/** @param key tells two reports apart; what they carry stays in memory, too big for a route. */
@Serializable private data class EditorRoute(val key: Long)

private const val SOURCE = "https://github.com/HagridLeVrai/Sidetrip"

@Composable
fun SidetripRoot(graph: Graph, incoming: Flow<Incoming>) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    when {
        settings.account == null -> Connect(graph, canGoBack = false, onDone = { graph.scope.launch { graph.sync.sync() } }, onBack = {})
        !settings.onboarded -> Permissions(graph)
        else -> Main(graph, incoming)
    }
}

@Composable
private fun Main(graph: Graph, incoming: Flow<Incoming>) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val inputs = remember { mutableMapOf<Long, EditorInput>() }

    fun report(input: EditorInput) {
        val key = System.nanoTime()
        inputs[key] = input
        nav.navigate(EditorRoute(key))
    }
    LaunchedEffect(incoming) {
        incoming.collect { request ->
            when (request) {
                is Incoming.App -> {
                    nav.navigate(AppRoute(request.id)) { launchSingleTop = true }
                    val app = graph.store.app(request.id)
                    val release = app?.latest
                    if (request.install && app != null && release != null && app.toInstall) {
                        if (graph.installs.canInstall) graph.installs.enqueue(app, release) else context.open(graph.installs.permissionIntent())
                    }
                }
                is Incoming.Thread -> nav.navigate(ThreadRoute(request.number)) { launchSingleTop = true }
                is Incoming.Report -> report(request.input)
            }
        }
    }
    fun open(tab: MainTab) {
        val route: Any = when (tab) {
            MainTab.APPS -> HomeRoute
            MainTab.REPORTS -> ReportsRoute
            MainTab.SETTINGS -> SettingsRoute
        }
        nav.navigate(route) {
            popUpTo(HomeRoute) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    NavHost(
        nav,
        startDestination = HomeRoute,
        enterTransition = { if (betweenTabs(initialState, targetState)) fadeIn() else slideInHorizontally { it / 6 } + fadeIn() },
        exitTransition = { if (betweenTabs(initialState, targetState)) fadeOut() else ExitTransition.None },
        popEnterTransition = { if (betweenTabs(initialState, targetState)) fadeIn() else EnterTransition.None },
        popExitTransition = { if (betweenTabs(initialState, targetState)) fadeOut() else slideOutHorizontally { it / 6 } + fadeOut() },
    ) {
        composable<HomeRoute> { Home(graph, nav, ::open, ::report) }
        composable<ReportsRoute> { Reports(graph, nav, ::open, ::report) }
        composable<SettingsRoute> { SettingsPage(graph, nav, ::open) }
        composable<ConnectRoute> {
            Connect(
                graph,
                canGoBack = true,
                onDone = {
                    graph.scope.launch { graph.sync.sync() }
                    nav.popBackStack()
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<LicensesRoute> { LicensesScreen { nav.popBackStack() } }
        composable<AppRoute> { entry -> AppPage(graph, nav, entry.toRoute<AppRoute>().id, ::report) }
        composable<ThreadRoute> { entry -> ThreadPage(graph, nav, entry.toRoute<ThreadRoute>().number) }
        composable<EditorRoute> { entry -> Editor(graph, nav, inputs[entry.toRoute<EditorRoute>().key] ?: EditorInput()) }
    }
}

private fun betweenTabs(from: NavBackStackEntry, to: NavBackStackEntry): Boolean {
    fun NavBackStackEntry.isTab() = destination.hasRoute<HomeRoute>() || destination.hasRoute<ReportsRoute>() || destination.hasRoute<SettingsRoute>()
    return from.isTab() && to.isTab()
}

@Composable
private fun Home(graph: Graph, nav: NavHostController, onTab: (MainTab) -> Unit, onReport: (EditorInput) -> Unit) {
    val context = LocalContext.current
    val apps by graph.store.apps.collectAsStateWithLifecycle()
    val reports by graph.reports.reports.collectAsStateWithLifecycle()
    val installs by graph.installs.states.collectAsStateWithLifecycle()
    val sync by graph.sync.status.collectAsStateWithLifecycle()
    val canInstall = refreshedOnResume { graph.installs.canInstall }

    fun install(app: StoreApp) {
        val release = app.latest ?: return
        when {
            // The page explains why the version in place has to leave first.
            app.conflictsWithInstalled -> nav.navigate(AppRoute(app.id))
            graph.installs.canInstall -> graph.installs.enqueue(app, release)
            else -> context.open(graph.installs.permissionIntent())
        }
    }
    HomeScreen(
        HomeState(
            apps = apps,
            questions = reports.filter { it.question != null },
            installs = installs,
            sync = sync,
            canInstall = canInstall,
            reportsWaiting = reports.count { it.waitsForMe },
        ),
        onAction = { action ->
            when (action) {
                is HomeAction.Open -> nav.navigate(AppRoute(action.appId))
                is HomeAction.Install -> install(action.app)
                // Sidetrip last: updating it closes it.
                HomeAction.InstallAll -> apps.filter { it.toInstall && !it.conflictsWithInstalled }.sortedBy { it.isSidetrip }.forEach(::install)
                is HomeAction.Cancel -> graph.installs.cancel(action.appId)
                is HomeAction.Launch -> context.launchApp(graph, action.appId)
                is HomeAction.Answer -> graph.scope.launch {
                    try {
                        graph.reports.reply(action.number, action.text)
                    } catch (_: IOException) {
                        withContext(Dispatchers.Main) { context.say(R.string.send_failed) }
                    }
                }
                is HomeAction.OpenThread -> nav.navigate(ThreadRoute(action.number))
                HomeAction.AllowInstalls -> context.open(graph.installs.permissionIntent())
                HomeAction.Report -> onReport(EditorInput())
                HomeAction.Refresh -> graph.scope.launch { graph.sync.sync() }
                HomeAction.FixProblem -> fix(graph, nav, sync.problem)
            }
        },
        onTab = onTab,
    )
}

private fun fix(graph: Graph, nav: NavHostController, problem: Problem?) {
    if (problem == Problem.BAD_TOKEN || problem == Problem.NO_ACCESS) {
        nav.navigate(ConnectRoute)
    } else {
        graph.scope.launch { graph.sync.sync() }
    }
}

@Composable
private fun Reports(graph: Graph, nav: NavHostController, onTab: (MainTab) -> Unit, onReport: (EditorInput) -> Unit) {
    val apps by graph.store.apps.collectAsStateWithLifecycle()
    val reports by graph.reports.reports.collectAsStateWithLifecycle()
    val sync by graph.sync.status.collectAsStateWithLifecycle()
    ReportsScreen(
        reports,
        apps,
        sync,
        onOpen = { nav.navigate(ThreadRoute(it)) },
        onReport = { onReport(EditorInput()) },
        onRefresh = { graph.scope.launch { graph.sync.sync() } },
        onFixProblem = { fix(graph, nav, sync.problem) },
        onTab = onTab,
    )
}

@Composable
private fun AppPage(graph: Graph, nav: NavHostController, id: String, onReport: (EditorInput) -> Unit) {
    val context = LocalContext.current
    val apps by graph.store.apps.collectAsStateWithLifecycle()
    val reports by graph.reports.reports.collectAsStateWithLifecycle()
    val installs by graph.installs.states.collectAsStateWithLifecycle()
    val app = apps.firstOrNull { it.id == id }
    if (app == null) {
        LaunchedEffect(Unit) { nav.popBackStack() }
        return
    }
    LaunchedEffect(id) { Notifications.cancelFor(context, id) }
    val checkedVersion = (app.latest ?: app.current)?.versionCode ?: 0
    var checked by remember(id, checkedVersion) { mutableStateOf(graph.settings.checks(id, checkedVersion)) }

    fun install(release: Release) {
        val installed = app.installed
        when {
            !graph.installs.canInstall -> context.open(graph.installs.permissionIntent())
            // Android refuses to go back in time or to change the signature: the old one leaves first.
            installed != null && (release.versionCode < installed.versionCode || app.toInstall && release == app.latest && app.conflictsWithInstalled) -> {
                graph.installs.installAfterRemoval(id, release.versionCode)
                context.open(uninstallIntent(id))
            }
            else -> graph.installs.enqueue(app, release)
        }
    }
    AppScreen(
        AppScreenState(
            app = app,
            install = installs[id],
            reports = reports.filter { it.appId == id }.sortedByDescending { it.open }.take(8),
            checked = checked,
        ),
        onAction = { action ->
            when (action) {
                AppAction.Back -> nav.popBackStack()
                is AppAction.Install -> install(action.release)
                AppAction.Cancel -> graph.installs.cancel(id)
                AppAction.Launch -> context.launchApp(graph, id)
                AppAction.Uninstall -> {
                    if (app.conflictsWithInstalled) app.latest?.let { graph.installs.installAfterRemoval(id, it.versionCode) }
                    context.open(uninstallIntent(id))
                }
                AppAction.SystemInfo -> context.open(appInfoIntent(id))
                AppAction.OpenSource -> context.browse("https://github.com/${app.entry.manifest.source}")
                AppAction.Report -> onReport(EditorInput(appId = id))
                is AppAction.OpenThread -> nav.navigate(ThreadRoute(action.number))
                is AppAction.Check -> {
                    checked = if (action.done) checked + action.label else checked - action.label
                    graph.settings.setChecks(id, checkedVersion, checked)
                }
            }
        },
    )
}

@Composable
private fun Editor(graph: Graph, nav: NavHostController, input: EditorInput) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val model = viewModel { EditorViewModel(context.applicationContext, graph, input) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(model::load) }
    val dictate = rememberDictation(model::dictated)
    EditorScreen(
        model.state,
        onAction = { action ->
            when (action) {
                EditorAction.Close -> {
                    nav.popBackStack()
                    if (input.fromElsewhere) activity?.moveTaskToBack(true)
                }
                EditorAction.PickPicture -> pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                EditorAction.Dictate -> dictate()
                EditorAction.Send -> model.send { number ->
                    nav.popBackStack()
                    if (input.fromElsewhere) {
                        context.say(R.string.report_sent)
                        activity?.moveTaskToBack(true)
                    } else {
                        nav.navigate(ThreadRoute(number))
                    }
                }
                else -> model.edit(action)
            }
        },
    )
}

@Composable
private fun ThreadPage(graph: Graph, nav: NavHostController, number: Int) {
    val context = LocalContext.current
    val model = viewModel(key = "thread:$number") { ThreadViewModel(context.applicationContext, graph, number) }
    val reports by graph.reports.reports.collectAsStateWithLifecycle()
    val apps by graph.store.apps.collectAsStateWithLifecycle()
    val installs by graph.installs.states.collectAsStateWithLifecycle()
    val report = reports.firstOrNull { it.number == number }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(number) {
        Notifications.cancelReport(context, number)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.follow() }
    }
    // Opened from a notification before the first reading: it arrives in a moment.
    if (report == null) return

    val app = apps.firstOrNull { it.id == report.appId }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(model::attach) }
    val dictate = rememberDictation { spoken -> model.draft = listOf(model.draft.trim(), spoken).filter { it.isNotEmpty() }.joinToString(" ") }
    val attached = remember(model.attached) { model.attached?.asImageBitmap() }
    ThreadScreen(
        ThreadState(
            report = report,
            app = app,
            install = app?.let { installs[it.id] },
            draft = model.draft,
            attached = attached,
            sending = model.sending,
            problem = model.problem,
        ),
        onAction = { action ->
            when (action) {
                ThreadAction.Back -> nav.popBackStack()
                is ThreadAction.Draft -> model.draft = action.text
                ThreadAction.Attach -> pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                ThreadAction.Detach -> model.detach()
                ThreadAction.Dictate -> dictate()
                ThreadAction.Send -> model.send()
                is ThreadAction.Answer -> model.answer(action.text)
                ThreadAction.Fixed -> model.fixed()
                ThreadAction.StillBroken -> model.stillBroken()
                is ThreadAction.Install -> app?.releases?.firstOrNull { it.versionCode == action.versionCode }?.let { release ->
                    if (graph.installs.canInstall) graph.installs.enqueue(app, release) else context.open(graph.installs.permissionIntent())
                }
                ThreadAction.Relaunch -> model.relaunch()
                ThreadAction.Close -> model.close()
                ThreadAction.Reopen -> model.reopen()
                ThreadAction.OpenOnGitHub -> context.browse("https://github.com/${graph.settings.current.account?.repo}/issues/$number")
            }
        },
        capture = { path -> captureOf(graph, path) },
    )
}

private val captures = LruCache<String, ImageBitmap>(12)

@Composable
private fun captureOf(graph: Graph, path: String): ImageBitmap? =
    produceState(captures.get(path), path) {
        if (value != null) return@produceState
        value = try {
            val file = graph.reports.capture(path)
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }?.also { captures.put(path, it) }
        } catch (_: IOException) {
            null
        }
    }.value

@Composable
private fun SettingsPage(graph: Graph, nav: NavHostController, onTab: (MainTab) -> Unit) {
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val sync by graph.sync.status.collectAsStateWithLifecycle()
    val reports by graph.reports.reports.collectAsStateWithLifecycle()
    val askNotifications = rememberNotificationRequest()
    SettingsScreen(
        SettingsState(
            settings = settings,
            sync = sync,
            notifications = refreshedOnResume { Notifications.allowed(context) },
            canInstall = refreshedOnResume { graph.installs.canInstall },
            version = BuildConfig.VERSION_NAME,
            reportsWaiting = reports.count { it.waitsForMe },
        ),
        onAction = { action ->
            when (action) {
                is SettingsAction.Theme -> graph.settings.update { it.copy(theme = action.mode) }
                is SettingsAction.Color -> graph.settings.update { it.copy(accent = action.accent) }
                is SettingsAction.Interval -> {
                    graph.settings.update { it.copy(syncMinutes = action.minutes) }
                    SyncWorker.schedule(context, action.minutes)
                }
                is SettingsAction.AutoFix -> graph.settings.update { it.copy(autoFix = action.on) }
                SettingsAction.Repository -> nav.navigate(ConnectRoute)
                SettingsAction.Notifications -> askNotifications()
                SettingsAction.Installs -> context.open(graph.installs.permissionIntent())
                SettingsAction.Source -> context.browse(SOURCE)
                SettingsAction.Licenses -> nav.navigate(LicensesRoute)
            }
        },
        onTab = onTab,
    )
}

@Composable
private fun Connect(graph: Graph, canGoBack: Boolean, onDone: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val model = viewModel { ConnectViewModel(graph, canGoBack) }
    ConnectScreen(
        model.state,
        onRepo = model::repo,
        onToken = model::token,
        onOpenTokenPage = { context.browse(it.toString()) },
        onConnect = { model.connect(onDone) },
        onBack = onBack,
    )
}

@Composable
private fun Permissions(graph: Graph) {
    val context = LocalContext.current
    PermissionsScreen(
        canInstall = refreshedOnResume { graph.installs.canInstall },
        canNotify = refreshedOnResume { Notifications.allowed(context) },
        onInstalls = { context.open(graph.installs.permissionIntent()) },
        onNotifications = rememberNotificationRequest(),
        onDone = { graph.settings.update { it.copy(onboarded = true) } },
    )
}

/** Permissions change outside the app: their state is read again each time it comes back. */
@Composable
private fun refreshedOnResume(read: () -> Boolean): Boolean {
    var value by remember { mutableStateOf(read()) }
    val latest by rememberUpdatedState(read)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { value = latest() }
    return value
}

@Composable
private fun rememberNotificationRequest(): () -> Unit {
    val context = LocalContext.current
    val settings = {
        context.open(
            Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    // Once refused for good, Android stops asking: its settings are the only way left.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (!granted) settings() }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !Notifications.allowed(context)) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            settings()
        }
    }
}

@Composable
private fun rememberDictation(onText: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
        }
    }
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.dictate_prompt))
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            context.say(R.string.no_dictation)
        }
    }
}

private fun Context.launchApp(graph: Graph, id: String) {
    val intent = launchIntent(id)
    if (intent == null) {
        say(R.string.cannot_open)
        return
    }
    graph.settings.lastLaunched = id
    open(intent)
}

private fun Context.browse(address: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse(address)))

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        say(R.string.cannot_open)
    }
}

private fun Context.say(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

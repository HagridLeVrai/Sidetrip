package io.github.hagridlevrai.sidetrip

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.hagridlevrai.sidetrip.Language.say
import io.github.hagridlevrai.sidetrip.data.Accent
import io.github.hagridlevrai.sidetrip.data.Account
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.Settings
import io.github.hagridlevrai.sidetrip.data.SyncStatus
import io.github.hagridlevrai.sidetrip.data.ThemeMode
import io.github.hagridlevrai.sidetrip.install.InstallState
import io.github.hagridlevrai.sidetrip.ui.app.AppScreen
import io.github.hagridlevrai.sidetrip.ui.app.AppScreenState
import io.github.hagridlevrai.sidetrip.ui.connect.ConnectScreen
import io.github.hagridlevrai.sidetrip.ui.connect.ConnectState
import io.github.hagridlevrai.sidetrip.ui.connect.PermissionsScreen
import io.github.hagridlevrai.sidetrip.ui.home.HomeScreen
import io.github.hagridlevrai.sidetrip.ui.home.HomeState
import io.github.hagridlevrai.sidetrip.ui.report.EditorScreen
import io.github.hagridlevrai.sidetrip.ui.report.EditorState
import io.github.hagridlevrai.sidetrip.ui.report.Mark
import io.github.hagridlevrai.sidetrip.ui.report.Tool
import io.github.hagridlevrai.sidetrip.ui.reports.ReportsScreen
import io.github.hagridlevrai.sidetrip.ui.settings.SettingsScreen
import io.github.hagridlevrai.sidetrip.ui.settings.SettingsState
import io.github.hagridlevrai.sidetrip.ui.theme.SidetripTheme
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadScreen
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws every screen for real, on the JVM, into `build/screens`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w412dp-h915dp-420dpi", application = Application::class)
class ScreensTest {
    @get:Rule(order = 0)
    val language = Language.Rule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val sync = SyncStatus(lastSuccess = System.currentTimeMillis())
    private val home = HomeState(
        apps = Samples.apps + Samples.potager,
        questions = listOf(Samples.question),
        installs = mapOf(Samples.carnet.id to InstallState.Downloading(12_000_000, 26_000_000)),
        sync = sync,
        reportsWaiting = 2,
    )

    private fun draw(name: String, dark: Boolean = false, accent: Accent = Accent.Default, content: @Composable () -> Unit) {
        // Some indicators never stop moving: the clock is driven by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            SidetripTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, accent, content)
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("${Language.folder}/$name.png")
    }

    @Test fun home() = draw("home") { HomeScreen(home, {}, {}) }

    @Test fun homeDark() = draw("home-dark", dark = true) { HomeScreen(home, {}, {}) }

    @Test fun homeGreen() = draw("home-green", accent = Accent.Fixed(0xFF2C6A2E.toInt())) { HomeScreen(home, {}, {}) }

    @Test fun homeOrangeDark() = draw("home-orange-dark", dark = true, accent = Accent.Fixed(0xFF984700.toInt())) { HomeScreen(home, {}, {}) }

    @Test fun homeEmpty() = draw("home-empty") { HomeScreen(HomeState(sync = sync), {}, {}) }

    @Test fun homeProblem() = draw("home-problem") {
        HomeScreen(home.copy(sync = SyncStatus(problem = Problem.BAD_TOKEN), canInstall = false), {}, {})
    }

    @Test fun app() = draw("app") { AppScreen(appState(), {}) }

    @Test fun appDark() = draw("app-dark", dark = true) { AppScreen(appState(), {}) }

    private fun appState() = AppScreenState(
        Samples.rebond,
        reports = listOf(Samples.collision, Samples.jump),
        checked = setOf(say("Écouter si le son reste calé", "Listen for the sound staying in sync")),
    )

    @Test fun appDownloading() = draw("app-downloading", dark = true) {
        AppScreen(
            AppScreenState(Samples.rebond, install = InstallState.Downloading(12_000_000, 31_000_000), reports = listOf(Samples.collision, Samples.jump)),
            {},
        )
    }

    @Test fun editor() = draw("editor") { EditorScreen(editorState(), {}) }

    @Test fun editorDark() = draw("editor-dark", dark = true) { EditorScreen(editorState(), {}) }

    @Test fun editorEmpty() = draw("editor-empty") {
        EditorScreen(EditorState(app = Samples.rebond, apps = Samples.apps, context = Samples.context.copy(log = null)), {})
    }

    private fun editorState() = EditorState(
        app = Samples.rebond,
        apps = Samples.apps,
        picture = Samples.picture(),
        marks = listOf(
            Mark(Tool.CIRCLE, Offset(0.53f, 0.55f), Offset(0.78f, 0.81f)),
            Mark(Tool.BLUR, Offset(0.04f, 0.05f), Offset(0.23f, 0.15f)),
            Mark(Tool.ARROW, Offset(0.24f, 0.62f), Offset(0.5f, 0.66f)),
        ),
        text = say("Au deuxième niveau, la balle traverse la raquette.", "On level two, the ball goes through the paddle."),
        context = Samples.context,
    )

    @Test fun thread() = draw("thread") {
        ThreadScreen(ThreadState(Samples.collision, Samples.rebond), {}, { Samples.picture().asImageBitmap() })
    }

    @Test fun threadDark() = draw("thread-dark", dark = true) {
        ThreadScreen(ThreadState(Samples.collision, Samples.rebond), {}, { Samples.picture().asImageBitmap() })
    }

    @Test fun threadQuestion() = draw("thread-question", dark = true) {
        ThreadScreen(ThreadState(Samples.question, Samples.potager, draft = say("Plutôt vers 19 h", "Around 7 pm instead")), {}, { null })
    }

    @Test fun reports() = draw("reports") {
        ReportsScreen(
            listOf(Samples.question, Samples.collision, Samples.jump, Samples.done),
            Samples.apps + Samples.potager,
            sync,
            {},
            {},
            {},
            {},
            {},
        )
    }

    @Test fun settings() = draw("settings") { SettingsScreen(settingsState(Accent.Default), {}, {}) }

    @Test fun settingsDark() {
        val purple = Accent.Fixed(0xFF6F43C0.toInt())
        draw("settings-dark", dark = true, accent = purple) { SettingsScreen(settingsState(purple, ThemeMode.DARK), {}, {}) }
    }

    private fun settingsState(accent: Accent, theme: ThemeMode = ThemeMode.LIGHT) = SettingsState(
        Settings(Account("HagridLeVrai/apk-store", ""), theme = theme, accent = accent),
        sync,
        version = "0.1.0",
        reportsWaiting = 2,
    )

    @Test fun connect() = draw("connect") { ConnectScreen(ConnectState(repo = "HagridLeVrai/apk-store"), {}, {}, {}, {}, {}) }

    @Test fun permissions() = draw("permissions") { PermissionsScreen(true, false, {}, {}, {}) }

    // A narrower phone, and a large text size.

    @Test
    @Config(qualifiers = NARROW)
    fun homeNarrow() = draw("home-narrow") { HomeScreen(home, {}, {}) }

    @Test
    @Config(qualifiers = NARROW)
    fun appNarrow() = draw("app-narrow") {
        AppScreen(AppScreenState(Samples.rebond, reports = listOf(Samples.collision, Samples.jump)), {})
    }

    @Test
    @Config(qualifiers = NARROW)
    fun editorNarrow() = draw("editor-narrow") { EditorScreen(editorState(), {}) }

    @Test
    @Config(qualifiers = NARROW)
    fun settingsNarrow() = draw("settings-narrow") { SettingsScreen(settingsState(Accent.Default), {}, {}) }

    @Test
    @Config(fontScale = 1.3f)
    fun appLargeText() = draw("app-large-text") {
        AppScreen(AppScreenState(Samples.rebond, reports = listOf(Samples.collision, Samples.jump)), {})
    }

    private companion object {
        const val NARROW = "fr-w360dp-h780dp-xhdpi"
    }
}

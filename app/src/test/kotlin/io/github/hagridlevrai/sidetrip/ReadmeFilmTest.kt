package io.github.hagridlevrai.sidetrip

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.hagridlevrai.sidetrip.Language.say
import io.github.hagridlevrai.sidetrip.data.Accent
import io.github.hagridlevrai.sidetrip.data.Author
import io.github.hagridlevrai.sidetrip.data.InstalledApp
import io.github.hagridlevrai.sidetrip.data.Labels
import io.github.hagridlevrai.sidetrip.data.Message
import io.github.hagridlevrai.sidetrip.data.Report
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.data.SyncStatus
import io.github.hagridlevrai.sidetrip.data.ThemeMode
import io.github.hagridlevrai.sidetrip.install.InstallState
import io.github.hagridlevrai.sidetrip.ui.home.HomeAction
import io.github.hagridlevrai.sidetrip.ui.home.HomeScreen
import io.github.hagridlevrai.sidetrip.ui.home.HomeState
import io.github.hagridlevrai.sidetrip.ui.report.EditorAction
import io.github.hagridlevrai.sidetrip.ui.report.EditorScreen
import io.github.hagridlevrai.sidetrip.ui.report.EditorState
import io.github.hagridlevrai.sidetrip.ui.report.exportPicture
import io.github.hagridlevrai.sidetrip.ui.theme.SidetripTheme
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadAction
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadScreen
import io.github.hagridlevrai.sidetrip.ui.thread.ThreadState
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/**
 * Films the real screens, touched for real, for the picture at the top of the README.
 *
 * Skipped unless `README_FILM` names a folder: see `tools/readme/build.py`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w412dp-h836dp-hdpi", application = Application::class)
class ReadmeFilmTest {
    @get:Rule(order = 0)
    val language = Language.Rule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private enum class Scene { HOME, EDITOR, THREAD }

    private val folder = System.getenv("README_FILM")?.let { File(it, Language.code) }
    private val steps = StringBuilder()
    private var frame = 0
    private var step = 1

    private val fixed = Samples.rebond.releases[0]
    private val night = Samples.rebond.releases[1].copy(publishedAt = Samples.at(11, 40))

    private var clock by mutableStateOf("11:41")
    private var scene by mutableStateOf(Scene.HOME)
    private var finger by mutableStateOf<Offset?>(null)
    private var rebond by mutableStateOf(rebond(installed = 28, latest = 30))
    private var install by mutableStateOf<InstallState?>(null)
    private var editor by mutableStateOf(
        EditorState(app = rebond, apps = listOf(rebond), picture = Samples.picture(), context = Samples.context),
    )
    private var report by mutableStateOf(
        Samples.collision.copy(labels = listOf("bug", Labels.IN_PROGRESS), messages = Samples.collision.messages.take(1)),
    )
    private var capture by mutableStateOf(Samples.picture().asImageBitmap())

    @Test
    fun film() {
        assumeTrue(folder != null)
        compose.mainClock.autoAdvance = false
        compose.setContent { SidetripTheme(ThemeMode.LIGHT, Accent.Default) { Phone() } }
        compose.mainClock.advanceTimeBy(1_500)

        // Claude has published a version.
        shoot(1_000)
        tap(hasText(string(R.string.install)))
        download { install = it }
        set { rebond = rebond(installed = 30, latest = 30) }
        shoot(700)

        // The tester shows what is wrong.
        step = 2
        tap(hasText(string(R.string.report)))
        set { scene = Scene.EDITOR; clock = "11:42" }
        shoot(700)
        circle()
        shoot(200)
        val words = say("Au deuxième niveau, la balle traverse la raquette.", "On level two, the ball goes through the paddle.").split(' ')
        for (count in 1..words.size) {
            set { editor = editor.copy(text = words.take(count).joinToString(" ")) }
            shoot(96)
        }
        shoot(600)
        tap(hasText(string(R.string.send)))
        set {
            val jpeg = exportPicture(Samples.picture(), editor.marks)
            capture = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size).asImageBitmap()
            scene = Scene.THREAD
        }
        shoot(700)

        // Claude asks, then fixes.
        step = 3
        set {
            clock = "11:43"
            say(Samples.collision.messages[1].copy(text = say("Reproduit. Ça arrive aussi de nuit ?", "Reproduced. Does it happen at night too?"), choices = listOf(say("Oui", "Yes"), say("Non", "No"))), Labels.QUESTION)
        }
        shoot(1_200)
        tap(hasText(say("Oui", "Yes")))
        shoot(700)
        set {
            clock = "11:51"
            rebond = rebond(installed = 30, latest = 31)
            say(Samples.collision.messages[3], Labels.TO_VALIDATE)
        }
        shoot(1_300)

        // The tester has the last word.
        step = 4
        tap(hasText(string(R.string.install)))
        download { install = it }
        set { rebond = rebond(installed = 31, latest = 31) }
        shoot(500)
        tap(hasText(string(R.string.its_fixed)))
        shoot(1_700)
        File(folder, "steps.txt").writeText(steps.toString())
    }

    @Composable
    private fun Phone() = Box {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
            Box(Modifier.fillMaxWidth().height(36.dp).padding(start = 28.dp, top = 6.dp), contentAlignment = Alignment.CenterStart) {
                Text(clock, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            AnimatedContent(
                scene,
                transitionSpec = { fadeIn(tween(220, 60)) + slideInHorizontally(tween(320)) { it / 8 } togetherWith fadeOut(tween(90)) },
            ) { shown ->
                when (shown) {
                    Scene.HOME -> HomeScreen(
                        HomeState(
                            apps = listOf(rebond, Samples.metronome, Samples.potager),
                            installs = listOfNotNull(install?.let { rebond.id to it }).toMap(),
                            sync = SyncStatus(lastSuccess = System.currentTimeMillis()),
                        ),
                        { if (it is HomeAction.Install) install = InstallState.Queued },
                        {},
                    )
                    Scene.EDITOR -> EditorScreen(editor, {
                        when (it) {
                            is EditorAction.Add -> editor = editor.copy(marks = editor.marks + it.mark)
                            EditorAction.Send -> editor = editor.copy(sending = true)
                            else -> {}
                        }
                    })
                    Scene.THREAD -> ThreadScreen(
                        ThreadState(report, rebond, install),
                        {
                            when (it) {
                                is ThreadAction.Answer -> say(Message(2, Author.TESTER, at = Samples.at(11, 44), text = it.text), Labels.IN_PROGRESS)
                                is ThreadAction.Install -> install = InstallState.Queued
                                ThreadAction.Fixed -> report = report.copy(open = false, labels = listOf("bug"))
                                else -> {}
                            }
                        },
                        { capture },
                    )
                }
            }
        }
        val touch = finger
        Box(
            Modifier.fillMaxSize().drawWithContent {
                if (touch == null) return@drawWithContent
                drawCircle(Color(0x33101828), 20.dp.toPx(), touch)
                drawCircle(Color(0xCCFFFFFF), 20.dp.toPx(), touch, style = Stroke(2.dp.toPx()))
            },
        )
    }

    private fun rebond(installed: Long, latest: Long): StoreApp {
        val releases = Samples.rebond.releases.map { if (it.versionCode == night.versionCode) night else it }.filter { it.versionCode <= latest }
        val name = Samples.rebond.releases.first { it.versionCode == installed }.versionName
        val base = Samples.rebond
        return base.copy(
            entry = base.entry.copy(manifest = base.entry.manifest.copy(releases = releases)),
            installed = InstalledApp(installed, name, updatedAt = Instant.parse(Samples.at(11, 41)).toEpochMilli()),
        )
    }

    private fun say(message: Message, status: String) {
        report = report.copy(messages = report.messages + message, labels = listOf("bug", status))
    }

    private fun string(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun set(change: () -> Unit) = compose.runOnUiThread(change)

    /** One picture every three frames of a 60 Hz screen. */
    private fun shoot(milliseconds: Int) = repeat(milliseconds / STEP) {
        compose.mainClock.advanceTimeBy(STEP.toLong())
        compose.onRoot().captureRoboImage(File(folder, "%04d.png".format(frame++)).path)
        steps.append(step).append('\n')
    }

    private fun download(show: (InstallState?) -> Unit) {
        val total = fixed.size
        for (tenth in 1..10) {
            set { show(InstallState.Downloading(total * tenth / 10, total)) }
            shoot(144)
        }
        set { show(InstallState.Installing) }
        shoot(192)
        set { show(null) }
    }

    private fun tap(what: SemanticsMatcher) {
        val at = compose.onAllNodes(what)[0].fetchSemanticsNode().boundsInRoot.center
        set { finger = at }
        shoot(192)
        compose.onRoot().performTouchInput { down(at) }
        shoot(96)
        compose.onRoot().performTouchInput { up() }
        shoot(48)
        set { finger = null }
        shoot(48)
    }

    private fun circle() {
        val picture = compose.onAllNodes(hasContentDescription(string(R.string.capture), substring = true))[0].fetchSemanticsNode().boundsInRoot
        fun at(x: Float, y: Float) = Offset(picture.left + picture.width * x, picture.top + picture.height * y)
        val from = at(0.53f, 0.55f)
        val to = at(0.78f, 0.81f)
        set { finger = from }
        shoot(192)
        compose.onRoot().performTouchInput { down(from) }
        for (part in 1..12) {
            val point = lerp(from, to, part / 12f)
            set { finger = point }
            compose.onRoot().performTouchInput { moveTo(point) }
            shoot(48)
        }
        compose.onRoot().performTouchInput { up() }
        shoot(48)
        set { finger = null }
        shoot(48)
    }

    private companion object {
        const val STEP = 48
    }
}

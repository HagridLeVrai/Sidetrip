package io.github.hagridlevrai.sidetrip

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.hagridlevrai.sidetrip.Language.say
import io.github.hagridlevrai.sidetrip.data.ApkBlob
import io.github.hagridlevrai.sidetrip.data.AppManifest
import io.github.hagridlevrai.sidetrip.data.Author
import io.github.hagridlevrai.sidetrip.data.InstalledApp
import io.github.hagridlevrai.sidetrip.data.Labels
import io.github.hagridlevrai.sidetrip.data.Message
import io.github.hagridlevrai.sidetrip.data.Release
import io.github.hagridlevrai.sidetrip.data.Report
import io.github.hagridlevrai.sidetrip.data.ReportContext
import io.github.hagridlevrai.sidetrip.data.StoreApp
import io.github.hagridlevrai.sidetrip.data.StoreEntry
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Invented apps, for the drawn screens. */
object Samples {
    private val zone = ZoneId.systemDefault()

    fun at(hour: Int, minute: Int, daysAgo: Long = 0): String =
        LocalDate.now().minusDays(daysAgo).atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toString()

    fun icon(name: String): File {
        val file = File(System.getProperty("java.io.tmpdir"), "sidetrip-$name.png")
        Samples::class.java.getResourceAsStream("/icons/$name.png")!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        return file
    }

    fun picture(): Bitmap = BitmapFactory.decodeFile(icon(say("game", "game-en")).path)

    private fun app(id: String, name: String, icon: String, installed: InstalledApp?, vararg releases: Release) = StoreApp(
        entry = StoreEntry(
            manifest = AppManifest(id = id, name = name, source = "compte/$id", releases = releases.toList()),
            manifestSha = id,
            apks = releases.associate { it.versionCode to ApkBlob("${it.versionCode}", it.size) },
        ),
        installed = installed,
        icon = icon(icon),
        sdk = 36,
    )

    val rebond = app(
        "com.example.rebond", say("Rebond", "Rebound"), "rebond", InstalledApp(30, "0.3.0"),
        Release(
            versionCode = 31,
            versionName = "0.3.1",
            publishedAt = at(11, 51),
            apk = "31.apk",
            size = 31_000_000,
            summary = say("collision corrigée", "collision fixed"),
            changes = listOf(say("La balle ne traverse plus la raquette", "The ball no longer goes through the paddle"), say("Le son suit chaque rebond", "The sound follows every bounce"), say("Nouveau décor pour la nuit", "New scenery at night")),
            checks = listOf(say("Finir deux niveaux sans perdre de balle", "Finish two levels without losing a ball"), say("Écouter si le son reste calé", "Listen for the sound staying in sync"), say("Jouer une partie de nuit", "Play a game at night")),
            fixes = listOf(12),
        ),
        Release(30, "0.3.0", at(9, 4, 1), "30.apk", 30_400_000, summary = say("niveaux de nuit", "night levels")),
        Release(28, "0.2.4", at(18, 30, 3), "28.apk", 28_900_000, summary = say("éditeur de niveaux", "level editor")),
    )

    val carnet = app(
        "com.example.carnet", say("Carnet de bord", "Logbook"), "carnet", InstalledApp(8, "0.9.0"),
        Release(9, "0.9.1", at(10, 20), "9.apk", 26_000_000, summary = say("recherche plus rapide", "faster search")),
    )

    val potager = app(
        "com.example.potager", say("Potager", "Veggie Patch"), "potager", InstalledApp(42, "0.4.2", updatedAt = LocalDate.now().minusDays(9).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()),
        Release(42, "0.4.2", at(16, 0, 2), "42.apk", 44_000_000),
    )

    val metronome = app(
        "com.example.metronome", say("Métronome", "Metronome"), "metronome",
        InstalledApp(20, "0.2.0", updatedAt = LocalDate.now().minusDays(1).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()),
        Release(20, "0.2.0", at(14, 0, 1), "20.apk", 19_000_000),
    )

    val apps = listOf(rebond, carnet, metronome)

    val collision = Report(
        number = 12,
        title = say("Collision de la raquette", "Paddle collision"),
        appId = rebond.id,
        kind = "bug",
        labels = listOf("bug", Labels.TO_VALIDATE),
        automatic = true,
        createdAt = at(11, 42),
        updatedAt = at(11, 51),
        commentCount = 3,
        messages = listOf(
            Message(0, Author.TESTER, at = at(11, 42), text = say("Au deuxième niveau, la balle traverse la raquette.", "On level two, the ball goes through the paddle."), captures = listOf("feedback/a.jpg")),
            Message(1, Author.CLAUDE, at = at(11, 43), text = say("Au-delà d’une certaine vitesse, la balle saute par-dessus la raquette entre deux images. Est-ce que ça arrive aussi de nuit ?", "Above a certain speed, the ball jumps right over the paddle between two frames of the game. Does it happen at night too?")),
            Message(2, Author.TESTER, at = at(11, 44), text = say("Oui, pareil.", "Yes, same thing.")),
            Message(3, Author.CLAUDE, at = at(11, 51), text = say("Corrigé dans la 0.3.1. Refais le niveau 2 pour vérifier.", "Fixed in 0.3.1. Play level 2 again to check."), release = 31),
        ),
    )

    val jump = Report(
        number = 14,
        title = say("Raquette trop lente", "Paddle too slow"),
        appId = rebond.id,
        kind = "bug",
        labels = listOf("bug", Labels.IN_PROGRESS),
        createdAt = at(10, 5),
        updatedAt = at(10, 12),
        messages = listOf(Message(0, Author.TESTER, at = at(10, 5), text = say("La raquette est trop lente.", "The paddle is too slow."))),
    )

    val question = Report(
        number = 15,
        title = say("Rappels d’arrosage", "Watering reminders"),
        appId = potager.id,
        labels = listOf(Labels.QUESTION),
        createdAt = at(9, 30),
        updatedAt = at(9, 30),
        messages = listOf(
            Message(0, Author.CLAUDE, at = at(9, 30), text = say("L’heure des rappels te convient ?", "Does the reminder time suit you?"), choices = listOf(say("Oui", "Yes"), say("Non, trop tôt", "No, too early"))),
        ),
    )

    val done = Report(
        number = 9,
        title = say("Écran noir au lancement", "Black screen at launch"),
        appId = metronome.id,
        open = false,
        createdAt = at(9, 30, 1),
        updatedAt = at(17, 30, 1),
        messages = listOf(Message(0, Author.TESTER, at = at(9, 30, 1), text = say("Écran noir au lancement", "Black screen at launch"))),
    )

    val context = ReportContext(
        appName = say("Rebond", "Rebound"),
        versionName = "0.3.0",
        versionCode = 30,
        commit = "a41f9c2",
        device = "Google Pixel 8",
        android = "Android 16",
        screen = "1080 × 2400, 420 dpi, 120 Hz",
        log = "11:42:07 niveau 2, vitesse 14,2\n11:42:08 balle y=1036\n11:42:08 balle y=1064, raquette y=1048",
    )
}

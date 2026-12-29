package io.github.hagridlevrai.sidetrip

import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment

/** The language of the drawn screens: French, or English with `SCREENS_LANGUAGE=en`. */
object Language {
    private val english = System.getenv("SCREENS_LANGUAGE") == "en"

    val code = if (english) "en" else "fr"
    val folder = "build/screens/$code"

    fun say(french: String, english: String) = if (this.english) english else french

    /** Goes before the Compose rule, which starts the activity. */
    class Rule : ExternalResource() {
        override fun before() {
            if (english) RuntimeEnvironment.setQualifiers("+en-rUS")
        }
    }
}

package io.github.hagridlevrai.sidetrip.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import io.github.hagridlevrai.sidetrip.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.roundToInt

private const val MEGA = 1_000_000.0

/** Whole megabytes, or one decimal under ten. */
fun megabytes(bytes: Long): String {
    val value = bytes / MEGA
    return if (value >= 10) value.roundToInt().toString() else String.format(Locale.getDefault(), "%.1f", value)
}

@Composable
fun sizeLabel(bytes: Long): String = LocalContext.current.getString(R.string.size, megabytes(bytes))

fun String.toInstantOrNull(): Instant? = try {
    ZonedDateTime.parse(this).toInstant()
} catch (_: DateTimeParseException) {
    null
}

/** The hour for today, then "yesterday", then the date. */
fun shortDate(context: Context, instant: Instant?, now: ZonedDateTime = ZonedDateTime.now()): String {
    val date = instant?.atZone(now.zone) ?: return ""
    val locale = context.resources.configuration.locales[0]
    return when {
        date.toLocalDate() == now.toLocalDate() -> date.format(DateTimeFormatter.ofPattern("HH:mm", locale))
        date.toLocalDate() == now.toLocalDate().minusDays(1) -> context.getString(R.string.yesterday)
        date.year == now.year -> date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale))
        else -> date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMyyyy"), locale))
    }
}

/** Same thing inside a sentence: "installed at 11:51", "installed yesterday", "installed on Dec 24". */
fun dateInSentence(context: Context, instant: Instant?, now: ZonedDateTime = ZonedDateTime.now()): String {
    val short = shortDate(context, instant, now)
    val day = instant?.atZone(now.zone)?.toLocalDate() ?: return ""
    return when (day) {
        now.toLocalDate() -> context.getString(R.string.at_time, short)
        now.toLocalDate().minusDays(1) -> short
        else -> context.getString(R.string.on_date, short)
    }
}

internal fun LocalDate.atNoon(zone: ZoneId): Instant = atTime(12, 0).atZone(zone).toInstant()

private val inline = Regex("""\*\*(.+?)\*\*|`([^`]+)`|\[([^\]]+)]\((https?://[^)\s]+)\)|(https?://[^\s)]+)""")
private val bullet = Regex("""(?m)^\s*[-*] (?:\[[ xX]] )?""")

/** The little Markdown a comment really uses: bold, code, links and bullets. */
fun lightMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    val source = text.replace(bullet, "• ").replace(Regex("""(?m)^#{1,6} (.+)$"""), "**$1**")
    var position = 0
    for (match in inline.findAll(source)) {
        append(source.substring(position, match.range.first))
        val (bold, code, label, target, url) = match.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(bold) }
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            else -> {
                val link = LinkAnnotation.Url(
                    target.ifEmpty { url },
                    TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)),
                )
                withLink(link) { append(label.ifEmpty { url }) }
            }
        }
        position = match.range.last + 1
    }
    append(source.substring(position))
}

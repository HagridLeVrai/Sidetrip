package io.github.hagridlevrai.sidetrip.ui.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Tool { CIRCLE, ARROW, BLUR }

/** Placed in the proportions of the picture, 0 to 1, so that the screen and the file sent agree. */
data class Mark(val tool: Tool, val from: Offset, val to: Offset) {
    val worthKeeping: Boolean get() = abs(from.x - to.x) + abs(from.y - to.y) > 0.03f
}

private val Ink = Color(0xFFFF5A52)
private const val LONG_SIDE = 1920

@Composable
fun AnnotatedPicture(
    bitmap: Bitmap,
    marks: List<Mark>,
    tool: Tool,
    onMark: (Mark) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val mosaic = remember(bitmap) { mosaicOf(bitmap) }
    var current by remember { mutableStateOf<Mark?>(null) }
    val keep by rememberUpdatedState(onMark)
    val chosen by rememberUpdatedState(tool)

    Canvas(
        modifier
            .aspectRatio(bitmap.width.toFloat() / bitmap.height)
            .semantics { contentDescription = description }
            .pointerInput(bitmap) {
                fun Offset.inPicture() = Offset((x / size.width).coerceIn(0f, 1f), (y / size.height).coerceIn(0f, 1f))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val slop = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    // From where the finger landed, not from where it was recognised as moving.
                    var mark = Mark(chosen, down.position.inPicture(), slop.position.inPicture())
                    var finished = false
                    try {
                        while (!finished) {
                            current = mark
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            mark = mark.copy(to = change.position.inPicture())
                            finished = change.changedToUp()
                            change.consume()
                        }
                    } finally {
                        current = null
                    }
                    if (finished && mark.worthKeeping) keep(mark)
                }
            },
    ) {
        drawImage(image, dstSize = size.rounded())
        drawMarks(marks + listOfNotNull(current), mosaic, 3.5.dp.toPx())
    }
}

/** The picture with its marks burnt in, ready to be sent. */
fun exportPicture(bitmap: Bitmap, marks: List<Mark>): ByteArray {
    val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
    val size = Size(copy.width.toFloat(), copy.height.toFloat())
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(copy.asImageBitmap()), size) {
        drawMarks(marks, mosaicOf(bitmap), maxOf(size.width, size.height) * 0.0055f)
    }
    return ByteArrayOutputStream().use { out ->
        copy.compress(Bitmap.CompressFormat.JPEG, 90, out)
        out.toByteArray()
    }
}

/** Big blocks on purpose: what is blurred must not be readable again. */
private fun mosaicOf(bitmap: Bitmap): ImageBitmap {
    val block = maxOf(bitmap.width, bitmap.height) / 36f
    val width = (bitmap.width / block).roundToInt().coerceAtLeast(1)
    val height = (bitmap.height / block).roundToInt().coerceAtLeast(1)
    val source = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    return Bitmap.createScaledBitmap(source, width, height, true).asImageBitmap()
}

private fun Size.rounded() = IntSize(width.roundToInt(), height.roundToInt())

private fun DrawScope.drawMarks(marks: List<Mark>, mosaic: ImageBitmap, stroke: Float) {
    // Blurred areas first: a circle or an arrow stays sharp on top of them.
    marks.filter { it.tool == Tool.BLUR }.forEach { mark ->
        val area = area(mark)
        clipRect(area.left, area.top, area.right, area.bottom) {
            drawImage(mosaic, dstSize = size.rounded(), filterQuality = FilterQuality.None)
        }
    }
    marks.forEach { mark ->
        when (mark.tool) {
            Tool.CIRCLE -> {
                val area = area(mark)
                drawOval(Ink, area.topLeft, area.size, style = Stroke(stroke))
            }
            Tool.ARROW -> drawArrow(place(mark.from), place(mark.to), stroke)
            Tool.BLUR -> Unit
        }
    }
}

private fun DrawScope.place(point: Offset) = Offset(point.x * size.width, point.y * size.height)

private fun DrawScope.area(mark: Mark): Rect {
    val a = place(mark.from)
    val b = place(mark.to)
    return Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, stroke: Float) {
    val angle = atan2(to.y - from.y, to.x - from.x)
    val head = stroke * 5
    drawLine(Ink, from, to, stroke, StrokeCap.Round)
    for (side in listOf(-1, 1)) {
        val a = angle + PI.toFloat() + side * 0.55f
        drawLine(Ink, to, Offset(to.x + head * cos(a), to.y + head * sin(a)), stroke, StrokeCap.Round)
    }
}

/** Reads a shared picture, scaled down to what a report needs. */
@Throws(IOException::class)
fun Context.readPicture(uri: Uri): Bitmap {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > LONG_SIDE) {
                val ratio = LONG_SIDE.toFloat() / longest
                decoder.setTargetSize((info.size.width * ratio).roundToInt(), (info.size.height * ratio).roundToInt())
            }
        }
    }
    @Suppress("DEPRECATION")
    val full = MediaStore.Images.Media.getBitmap(contentResolver, uri)
    val longest = maxOf(full.width, full.height)
    if (longest <= LONG_SIDE) return full
    val ratio = LONG_SIDE.toFloat() / longest
    return Bitmap.createScaledBitmap(full, (full.width * ratio).roundToInt(), (full.height * ratio).roundToInt(), true)
}

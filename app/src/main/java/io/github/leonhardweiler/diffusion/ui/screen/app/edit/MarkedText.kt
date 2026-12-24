package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Look
import io.github.leonhardweiler.diffusion.data.index.Looks
import io.github.leonhardweiler.diffusion.data.index.Ref
import io.github.leonhardweiler.diffusion.data.index.linksMarked
import io.github.leonhardweiler.diffusion.data.index.shown
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.refStyle

internal const val CODE_ALPHA = 0.07f

internal fun spanOf(look: Look) = when (look) {
    Look.Title -> SpanStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Look.Heading -> SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Look.Subheading -> SpanStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold)
    Look.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
    Look.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
    Look.Struck -> SpanStyle(textDecoration = TextDecoration.LineThrough)
    Look.Code, Look.CodeBlock, Look.Table ->
        SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, letterSpacing = 0.sp)
}

/** For a message that is being typed: its links are shown with their labels only. */
@Composable
internal fun rememberMarkedText(targets: Set<String>): OutputTransformation {
    val linkStyle = refStyle()
    // a new transformation would restart the keyboard
    val known by rememberUpdatedState(targets)

    return remember(linkStyle) {
        OutputTransformation {
            val shown = linksMarked(asCharSequence().toString()).shown()

            shown.marked.signs.asReversed().forEach { replace(it.range.first, it.range.last + 1, it.shown) }
            shown.marked.links.forEach {
                val range = shown.range(it.range)
                if (it !is Ref || it.fileName in known) addStyle(linkStyle, range.first, range.last + 1)
            }
        }
    }
}

/** What stands for the signs and is no letter. */
internal fun DrawScope.drawSigns(
    looks: Looks,
    layout: TextLayoutResult,
    color: Color,
    accent: Color,
    onAccent: Color,
) {
    // the lines behind the last one shown are not in the layout
    val text = layout.layoutInput.text
    val end = layout.getLineEnd(layout.lineCount - 1, visibleEnd = true)

    looks.styled.forEach {
        if (it.look != Look.CodeBlock || it.range.first >= end) return@forEach
        val top = layout.getLineTop(layout.getLineForOffset(it.range.first))
        val bottom = layout.getLineBottom(layout.getLineForOffset(minOf(it.range.last + 1, end)))
        val edge = 8.dp.toPx()
        drawRoundRect(
            color = color.copy(alpha = CODE_ALPHA),
            topLeft = Offset(-edge, top),
            size = Size(size.width + 2 * edge, bottom - top),
            cornerRadius = CornerRadius(edge),
        )
    }

    looks.drawn.forEach { sign ->
        sign.range.forEach letters@{ letter ->
            if (letter >= end) return@letters
            val box = layout.getBoundingBox(letter)
            when (val drawn = sign.drawn) {
                Drawn.Bullet -> drawCircle(color, radius = 2.5.dp.toPx(), center = box.center)
                Drawn.Open, Drawn.Done -> drawCheckBox(box, drawn == Drawn.Done, color, accent, onAccent)
                Drawn.Line -> drawLine(
                    color = color.copy(alpha = 0.3f),
                    start = Offset(0f, box.center.y),
                    end = Offset(size.width, box.center.y),
                    strokeWidth = 1.dp.toPx(),
                )
                Drawn.Quote -> {
                    val lineEnd = text.indexOfAny(charArrayOf('\n', '\u200B'), letter).let { if (it == -1) end else minOf(it, end) }
                    val x = box.left + 4.dp.toPx()
                    drawLine(
                        color = accent,
                        start = Offset(x, box.top),
                        end = Offset(x, layout.getLineBottom(layout.getLineForOffset(lineEnd))),
                        strokeWidth = 3.dp.toPx(),
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawCheckBox(at: Rect, isDone: Boolean, color: Color, accent: Color, onAccent: Color) {
    val side = 17.dp.toPx()
    val start = Offset(at.left, at.center.y - side / 2)
    val corner = CornerRadius(4.dp.toPx())
    val line = 2.dp.toPx()

    if (!isDone) return drawRoundRect(
        color = color.copy(alpha = 0.7f),
        topLeft = start + Offset(line / 2, line / 2),
        size = Size(side - line, side - line),
        cornerRadius = corner,
        style = Stroke(line),
    )

    drawRoundRect(accent, start, Size(side, side), corner)
    drawPath(
        path = Path().apply {
            moveTo(start.x + side * 0.24f, start.y + side * 0.52f)
            lineTo(start.x + side * 0.43f, start.y + side * 0.71f)
            lineTo(start.x + side * 0.77f, start.y + side * 0.32f)
        },
        color = onAccent,
        style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

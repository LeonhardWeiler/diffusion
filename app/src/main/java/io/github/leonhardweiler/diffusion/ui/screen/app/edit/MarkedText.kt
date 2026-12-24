package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Look
import io.github.leonhardweiler.diffusion.data.index.Looks
import io.github.leonhardweiler.diffusion.data.index.Mark
import io.github.leonhardweiler.diffusion.data.index.Marked
import io.github.leonhardweiler.diffusion.data.index.Ref
import io.github.leonhardweiler.diffusion.data.index.bySource
import io.github.leonhardweiler.diffusion.data.index.linesAround
import io.github.leonhardweiler.diffusion.data.index.placesOf
import io.github.leonhardweiler.diffusion.data.index.shownIn
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.hitStyle
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.refStyle

internal const val CODE_ALPHA = 0.07f

/** As wide as a box: "- [" */
private const val LETTERS_UNDER_A_SIGN = 3

private val unseen = SpanStyle(color = Color.Transparent, letterSpacing = 2.sp)
private val gone = SpanStyle(fontSize = 0.sp)

/** Remembers the last text, so that a caret in another line does not read all of it again. */
internal class Marks(private val mark: (String) -> Marked) {
    private var marked = mark("")

    fun of(source: CharSequence): Marked {
        if (!marked.text.contentEquals(source)) marked = mark(source.toString())
        return marked
    }
}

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

private fun lineHeightOf(look: Look?) = when (look) {
    Look.Title -> 36.sp
    Look.Heading -> 32.sp
    Look.Subheading -> 28.sp
    else -> TextUnit.Unspecified
}

/**
 * Shows the text without its signs and marks [words].
 * While [isWriting], the lines of the selection keep their signs: what is copied is what is seen.
 */
@Composable
internal fun rememberMarkedText(
    marks: Marks,
    targets: Set<String>,
    words: List<String> = emptyList(),
    isWriting: () -> Boolean = { false },
): OutputTransformation {
    val linkStyle = refStyle()
    val hitStyle = hitStyle()
    val dim = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
    val code = SpanStyle(background = MaterialTheme.colorScheme.onSurface.copy(alpha = CODE_ALPHA))
    // a new transformation would restart the keyboard
    val known by rememberUpdatedState(targets)
    val marked by rememberUpdatedState(words)
    val writing by rememberUpdatedState(isWriting)

    return remember(marks, linkStyle, hitStyle, dim, code) {
        OutputTransformation {
            val all = marks.of(asCharSequence())
            val written = if (writing()) linesAround(all.text, selection.min, selection.max) else null
            val shown = all.shownIn(written)

            val selected = written.takeUnless { selection.collapsed }
            val lines = (if (all.isHeavy) all.blocks else all.lines).filter {
                selected == null || it.range.last < selected.first || it.range.first > selected.last
            }
            // a line break at the edge of a paragraph is drawn as an empty line
            val breaks = lines.flatMapTo(mutableSetOf()) { listOf(it.range.first - 1, it.range.last + 1) }
                .filter { it in 0 until length }
                .map { Mark(it..it, "\u200B") }

            // in one go from the end: the buffer copies the whole text for a change far from the last one
            (shown.signs + breaks).sortedWith(bySource).asReversed()
                .forEach { replace(it.range.first, it.range.last + 1, it.shown) }

            // Android copies the whole text for every line it draws if the text is long and pure ASCII
            append("\u200B")

            lines.forEach {
                addStyle(
                    ParagraphStyle(lineHeight = lineHeightOf(it.look), textIndent = TextIndent(restLine = it.indent.em)),
                    shown.offset(it.range.first),
                    shown.offset(it.range.last + 1) + 1,
                )
            }

            fun style(style: SpanStyle, range: IntRange) {
                if (!range.isEmpty()) addStyle(style, range.first, range.last + 1)
            }

            all.styled.forEach {
                style(spanOf(it.look), shown.range(it.range))
                if (it.look == Look.Code) style(code, shown.range(it.range))
            }
            all.links.forEach { if (it !is Ref || it.fileName in known) style(linkStyle, shown.range(it.range)) }
            if (written != null) all.signs.forEach {
                if (!it.isAlways && it.range.first in written) style(dim, shown.range(it.range))
            }
            shown.veiled.forEach {
                val range = shown.range(it.range)
                val end = if (it.drawn == null || it.drawn == Drawn.Quote) range.first else minOf(range.first + LETTERS_UNDER_A_SIGN, range.last + 1)
                style(unseen, range.first until end)
                if (it.drawn != null || it.shown.isEmpty()) style(gone, end..range.last)
            }
            placesOf(marked, shown.text).forEach { style(hitStyle, it) }
        }
    }
}

/** What stands for the signs and is no letter. The bar of a quote is [quoteInset] in its sign. */
internal fun DrawScope.drawSigns(
    looks: Looks,
    layout: TextLayoutResult,
    color: Color,
    accent: Color,
    onAccent: Color,
    quoteInset: Dp = 4.dp,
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
                    val x = box.left + quoteInset.toPx()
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

private fun DrawScope.drawCheckBox(at: Rect, isDone: Boolean, color: Color, accent: Color, onAccent: Color) {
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

package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.ReplacementSpan
import android.text.style.UpdateAppearance
import android.text.style.UpdateLayout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Link
import io.github.leonhardweiler.diffusion.data.index.Look
import io.github.leonhardweiler.diffusion.data.index.Mark
import io.github.leonhardweiler.diffusion.data.index.Marked
import io.github.leonhardweiler.diffusion.data.index.Ref
import io.github.leonhardweiler.diffusion.data.index.WebLink
import io.github.leonhardweiler.diffusion.data.index.placesOf
import io.github.leonhardweiler.diffusion.data.index.signsOnLetters

internal data class NoteInk(
    val text: Color,
    val dim: Color,
    val accent: Color,
    val onAccent: Color,
    val hit: Color,
    val density: Density,
)

/** Equal spans on the same letters are kept: Android lays the line out again for each one that comes or goes. */
internal sealed interface NoteSpan : UpdateAppearance

/** [priority]: a higher one is applied first, so a lower one wins. */
internal data class Placed(val start: Int, val end: Int, val span: NoteSpan, val priority: Int = 0) {
    val flags get() = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (priority shl Spanned.SPAN_PRIORITY_SHIFT)
}

internal data class LookSpan(val look: Look, val ink: NoteInk) : MetricAffectingSpan(), NoteSpan {
    override fun updateDrawState(paint: TextPaint) {
        updateMeasureState(paint)
        if (look == Look.Struck) paint.isStrikeThruText = true
        if (look == Look.Code) paint.bgColor = ink.text.copy(alpha = CODE_ALPHA).toArgb()
    }

    override fun updateMeasureState(paint: TextPaint) {
        val size = when (look) {
            Look.Title -> 24.sp
            Look.Heading -> 20.sp
            Look.Subheading -> 17.sp
            Look.Code, Look.CodeBlock, Look.Table -> 14.sp
            Look.Bold, Look.Italic, Look.Struck -> null
        }
        if (size != null) paint.textSize = with(ink.density) { size.toPx() }

        val font = paint.typeface ?: Typeface.DEFAULT
        val weight = if (font.isBold) BOLD_WEIGHT else NORMAL_WEIGHT
        when (look) {
            Look.Title, Look.Heading, Look.Subheading, Look.Bold ->
                paint.typeface = Typeface.create(font, BOLD_WEIGHT, font.isItalic)
            Look.Italic -> paint.typeface = Typeface.create(font, weight, true)
            Look.Code, Look.CodeBlock, Look.Table -> {
                paint.typeface = Typeface.create(Typeface.MONOSPACE, weight, font.isItalic)
                paint.letterSpacing = 0f
            }
            Look.Struck -> {}
        }
    }
}

/** Letters that take no room. A line cannot break around them, as it can around a [SignSpan]. */
internal data class GoneSpan(val isAlways: Boolean) : MetricAffectingSpan(), NoteSpan {
    override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)

    override fun updateMeasureState(paint: TextPaint) {
        paint.textSize = 0f
    }
}

internal data class ColorSpan(val color: Color) : CharacterStyle(), NoteSpan {
    override fun updateDrawState(paint: TextPaint) {
        paint.color = color.toArgb()
    }
}

internal data class HitSpan(val color: Color) : CharacterStyle(), NoteSpan {
    override fun updateDrawState(paint: TextPaint) {
        paint.bgColor = color.toArgb()
    }
}

/** The range of [link] is empty: the letters under the span are its place. */
internal data class LinkSpan(val link: Link, val color: Color) : CharacterStyle(), NoteSpan {
    override fun updateDrawState(paint: TextPaint) {
        paint.color = color.toArgb()
        paint.isUnderlineText = true
    }
}

/** [shown] or what is [drawn] instead of the letters. */
internal data class SignSpan(val shown: String, val drawn: Drawn?, val ink: NoteInk) : ReplacementSpan(), NoteSpan, UpdateLayout {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, metrics: Paint.FontMetricsInt?): Int {
        if (metrics != null) paint.getFontMetricsInt(metrics)
        return paint.measureText(shown).toInt()
    }

    override fun draw(
        canvas: Canvas, text: CharSequence, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint,
    ) {
        if (drawn == null) return canvas.drawText(shown, x, y.toFloat(), paint)

        val line = paint.fontMetrics
        val box = Rect(x, y + line.ascent, x + paint.measureText(shown), y + line.descent)
        drawOn(canvas, ink.density) {
            when (drawn) {
                Drawn.Bullet -> drawCircle(ink.text, radius = 2.5.dp.toPx(), center = box.center)
                Drawn.Open, Drawn.Done -> drawCheckBox(box, drawn == Drawn.Done, ink.text, ink.accent, ink.onAccent)
                Drawn.Line -> drawLine(
                    color = ink.text.copy(alpha = 0.3f),
                    start = Offset(0f, box.center.y),
                    end = Offset(size.width, box.center.y),
                    strokeWidth = 1.dp.toPx(),
                )
                Drawn.Quote -> {}
            }
        }
    }
}

/** Where the line wraps, it goes on further in. The bars of a quote are in front of all of it. */
internal data class IndentSpan(val rest: Int, val bars: Int, val ink: NoteInk) : LeadingMarginSpan, NoteSpan, UpdateLayout {
    override fun getLeadingMargin(first: Boolean) = if (first) 0 else rest

    override fun drawLeadingMargin(
        canvas: Canvas, paint: Paint, x: Int, direction: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout,
    ) {
        drawOn(canvas, ink.density) {
            repeat(bars) {
                val at = x + rest * it / bars + 4.dp.toPx()
                drawLine(ink.accent, Offset(at, top.toFloat()), Offset(at, bottom.toFloat()), strokeWidth = 3.dp.toPx())
            }
        }
    }
}

internal inline fun drawOn(canvas: Canvas, density: Density, crossinline draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) =
    CanvasDrawScope().draw(
        density = density,
        layoutDirection = LayoutDirection.Ltr,
        canvas = androidx.compose.ui.graphics.Canvas(canvas),
        size = Size(canvas.width.toFloat(), canvas.height.toFloat()),
    ) { draw() }

/**
 * What [marked], which starts at [from] of the whole text, looks like.
 * The signs in the lines that are [written] are seen. [em] is the width of the letter.
 */
internal fun spansOf(
    marked: Marked,
    from: Int,
    written: IntRange?,
    targets: Set<String>,
    words: List<String>,
    em: Float,
    ink: NoteInk,
): List<Placed> = buildList {
    val text = marked.text
    fun place(range: IntRange, span: NoteSpan, priority: Int = 0) {
        if (!range.isEmpty()) add(Placed(from + range.first, from + range.last + 1, span, priority))
    }
    fun isWritten(sign: Mark) = written != null && from + sign.range.first in written

    val signs = marked.signsOnLetters()
    val quotes = signs.filter { it.drawn == Drawn.Quote && !isWritten(it) }.associate { it.range.first to it.shown.length }

    marked.lines.forEach {
        if (it.indent > 0f) place(it.range, IndentSpan((it.indent * em).toInt(), quotes[it.range.first] ?: 0, ink))
    }
    marked.styled.forEach { place(it.range, LookSpan(it.look, ink), priority = if (it.look <= Look.Subheading) 2 else 1) }

    signs.forEach { sign ->
        val (range, shown, drawn, isAlways) = sign
        when {
            isAlways -> {
                val label = range.last - 1 - shown.length
                place(range.first until label, GoneSpan(isAlways = true))
                place(label + shown.length..range.last, GoneSpan(isAlways = true))
            }
            isWritten(sign) -> place(range, ColorSpan(ink.dim))
            shown.isNotEmpty() -> place(range, SignSpan(shown, drawn, ink))
            // a line without any height would jump when it is written in
            text.isLine(range) -> place(range, ColorSpan(Color.Transparent))
            else -> place(range, GoneSpan(isAlways = false))
        }
    }

    marked.links.forEach { link ->
        when (link) {
            is Ref -> if (link.fileName in targets) place(link.range, LinkSpan(link.copy(range = IntRange.EMPTY), ink.accent), priority = 1)
            is WebLink -> place(link.range, LinkSpan(link.copy(range = IntRange.EMPTY), ink.accent), priority = 1)
        }
    }
    placesOf(words, text).forEach { place(it, HitSpan(ink.hit)) }
}

private fun String.isLine(range: IntRange) =
    (range.first == 0 || this[range.first - 1] == '\n') && (range.last == lastIndex || this[range.last + 1] == '\n')

private const val NORMAL_WEIGHT = 400
private const val BOLD_WEIGHT = 700

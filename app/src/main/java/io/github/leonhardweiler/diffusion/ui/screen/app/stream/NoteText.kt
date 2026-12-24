package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.leonhardweiler.diffusion.data.index.Drawing
import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Link
import io.github.leonhardweiler.diffusion.data.index.Look
import io.github.leonhardweiler.diffusion.data.index.Looks
import io.github.leonhardweiler.diffusion.data.index.Ref
import io.github.leonhardweiler.diffusion.data.index.WebLink
import io.github.leonhardweiler.diffusion.data.index.placesOf
import io.github.leonhardweiler.diffusion.helper.openUrlInBrowser
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.BOX_SIDE
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.CODE_ALPHA
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.drawCheckBox
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.drawSigns
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.spanOf
import kotlin.math.roundToInt

/** The ends of a line that is a paragraph of its own: a line break there would be drawn as an empty line. */
private const val NO_BREAK = '\u200B'

private val BOX_EDGE = 8.dp

/** The first [maxLines] of [text] with its [looks], its [links] and the marked [words]. */
@Composable
internal fun NoteText(
    text: String,
    looks: Looks,
    links: List<Link>,
    words: List<String>,
    maxLines: Int,
    onTick: (box: Int, isTicked: Boolean) -> Unit,
    onGoTo: (fileName: String) -> Unit,
) {
    val linkStyle = refStyle()
    val hitStyle = hitStyle()
    val color = LocalContentColor.current
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val context = LocalContext.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

    val shown = remember(text, looks, links, words, maxLines, onGoTo, linkStyle, hitStyle, color, context) {
        // 1 line more than is seen, so that the layout knows that the text goes on
        val seen = text.lineSequence().take(maxLines + 1).joinToString("\n")
        val hanging = looks.lines.filter { it.indent > 0f && it.range.first < seen.length }

        buildAnnotatedString {
            append(
                String(
                    seen.toCharArray().also { letters ->
                        hanging.forEach {
                            if (it.range.first > 0) letters[it.range.first - 1] = NO_BREAK
                            if (it.range.last + 1 < letters.size) letters[it.range.last + 1] = NO_BREAK
                        }
                    }
                )
            )

            fun style(style: SpanStyle, range: IntRange) {
                val end = minOf(range.last + 1, seen.length)
                if (range.first < end) addStyle(style, range.first, end)
            }

            hanging.forEach {
                addStyle(
                    ParagraphStyle(textIndent = TextIndent(restLine = it.indent.em)),
                    it.range.first,
                    minOf(it.range.last + 2, seen.length),
                )
            }
            looks.styled.forEach {
                val look = if (it.look == Look.Title || it.look == Look.Heading) Look.Subheading else it.look
                style(spanOf(look), it.range)
                if (look == Look.Code) style(SpanStyle(background = color.copy(alpha = CODE_ALPHA)), it.range)
            }
            links.forEach { link ->
                val end = minOf(link.range.last + 1, seen.length)
                if (link.range.first >= end) return@forEach
                val clickable = when (link) {
                    is Ref -> LinkAnnotation.Clickable(link.fileName) { onGoTo(link.fileName) }
                    is WebLink -> LinkAnnotation.Clickable(link.url) { openUrlInBrowser(context, link.url) }
                }
                style(linkStyle, link.range)
                addLink(clickable, link.range.first, end)
            }
            placesOf(words, seen).forEach { style(hitStyle, it) }
        }
    }

    val boxes = remember(looks) { looks.drawn.filter { it.drawn.isBox } }
    val ticks = boxes.mapIndexed { box, sign -> key(box) { rememberTick(sign.drawn == Drawn.Done) } }

    Box {
        Text(
            text = shown,
            modifier = Modifier.fillMaxWidth().drawBehind {
                layout?.let {
                    drawSigns(looks, it, color, accent, onAccent)
                    boxes.forEachIndexed { box, sign ->
                        it.placeOf(sign)?.let { place -> drawCheckBox(place, ticks[box].value, color, accent, onAccent) }
                    }
                    drawMore(it, color)
                }
            },
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout = it },
            style = MaterialTheme.typography.bodyLarge,
        )

        boxes.forEachIndexed { box, sign ->
            val place = layout?.takeIf { it.layoutInput.text == shown }?.placeOf(sign) ?: return@forEachIndexed
            val line = shown.text.substring(sign.range.last + 1).substringBefore('\n').substringBefore(NO_BREAK).trim()
            var isTicked by ticks[box]

            with(LocalDensity.current) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((place.left - BOX_EDGE.toPx()).roundToInt(), place.top.roundToInt()) }
                        .size(BOX_SIDE + BOX_EDGE * 2, place.height.toDp())
                        .toggleable(isTicked, interactionSource = null, indication = null, role = Role.Checkbox) {
                            isTicked = it
                            onTick(box, it)
                        }
                        .semantics { contentDescription = line },
                )
            }
        }
    }
}

/** Null if the text is cut before [sign]. */
private fun TextLayoutResult.placeOf(sign: Drawing) =
    if (sign.range.first < getLineEnd(lineCount - 1, visibleEnd = true)) getBoundingBox(sign.range.first) else null

/** The text has no ellipsis of its own if it is cut between 2 paragraphs. */
private fun DrawScope.drawMore(layout: TextLayoutResult, color: Color) {
    val last = layout.lineCount - 1
    // isLineEllipsized of Compose 1.11.4 crashes if the text has several paragraphs
    val isEllipsized = layout.getLineEnd(last, visibleEnd = true) < layout.getLineEnd(last)
    if (!layout.didOverflowHeight || isEllipsized) return

    val gap = 4.dp.toPx()
    val start = minOf(layout.getLineRight(last) + gap, size.width - 3 * gap)
    repeat(3) { drawCircle(color, 1.dp.toPx(), Offset(start + it * gap, layout.getLineBaseline(last) - 1.dp.toPx())) }
}

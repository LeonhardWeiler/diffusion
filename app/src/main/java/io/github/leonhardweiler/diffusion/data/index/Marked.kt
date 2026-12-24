package io.github.leonhardweiler.diffusion.data.index

enum class Look { Title, Heading, Subheading, Bold, Italic, Struck, Code, CodeBlock, Table }

enum class Drawn {
    Bullet, Open, Done, Quote, Line;

    val isBox get() = this == Open || this == Done
}

/** Seen as [shown] while nobody writes in its line, or [isAlways]. What is [drawn] lies on each letter of [shown]. */
data class Mark(
    val range: IntRange,
    val shown: String = "",
    val drawn: Drawn? = null,
    val isAlways: Boolean = false,
)

internal val bySource = compareBy<Mark>({ it.range.first }, { it.range.last })

data class Styled(val range: IntRange, val look: Look)

/** A line that is a paragraph of its own. Where it wraps, it goes on [indent] em further in. */
data class OwnLine(val range: IntRange, val look: Look? = null, val indent: Float = 0f)

/** A sign that is drawn on the letters in [range]. */
data class Drawing(val range: IntRange, val drawn: Drawn)

/** What a text without its signs looks like. */
data class Looks(
    val styled: List<Styled> = emptyList(),
    val lines: List<OwnLine> = emptyList(),
    val drawn: List<Drawing> = emptyList(),
)

data class Rendered(val text: String, val looks: Looks, val links: List<Link>)

class Marked(
    val text: String,
    val signs: List<Mark>,
    val styled: List<Styled> = emptyList(),
    val links: List<Link> = emptyList(),
    val lines: List<OwnLine> = emptyList(),
)

private const val EM = "\u2003"
private const val EM_WITH_SPACING = 1.03f
private const val TAB = 4
private const val SPACES_PER_LEVEL = 2
private const val MAX_TABLE_CHARS = 40

private val fence = Regex("""^ {0,3}(`{3,}|~{3,})[^`]*$""")
private val heading = Regex("""^(#{1,6})[ \t]+(?=\S)""")
private val line = Regex("""^ {0,3}([-*_])[ \t]*(?:\1[ \t]*){2,}$""")
private val quote = Regex("""^ {0,3}(?:>[ \t]?)+""")
private val item = Regex("""^([ \t]*)(?:[-*+]|(\d{1,9})[.)])[ \t]+(?:\[([ xX])][ \t]+)?""")
private val tableLine = Regex("""^[ \t]*\|?[ \t]*:?-+:?[ \t]*(?:\|[ \t]*:?-+:?[ \t]*)*\|?[ \t]*$""")
private val webTarget = Regex("""(?:https?://|www\.|mailto:).+""", RegexOption.IGNORE_CASE)

private val inline = listOf(
    """\\[\\`*_{}\[\]()#+\-.!~|>]""",
    """(?<ticks>`+)(?!`).+?(?<!`)\k<ticks>(?!`)""",
    """\[\[[^\[\]\n]+]]""",
    """!?\[[^\[\]]+]\([^\s()]*(?:\([^\s()]*\)[^\s()]*)*(?:[ \t]+"[^"]*")?\)""",
    """(?:https?://|www\.)[^\s*]+""",
    """\*\*(?=\S).+?(?<=\S)\*\*(?!\*)""",
    """(?<![\p{L}\d_])__(?=\S).+?(?<=\S)__(?![\p{L}\d_])""",
    """~~(?=\S).+?(?<=\S)~~""",
    """\*(?=[^\s*]).+?(?<=[^\s*])\*(?!\*)""",
    """(?<![\p{L}\d_])_(?=[^\s_]).+?(?<=[^\s_])_(?![\p{L}\d_])""",
).joinToString("|").toPattern()

/** Only links, in a file that is not Markdown. */
fun linksMarked(text: String): Marked {
    val refs = refsIn(text)
    return Marked(text, refs.map { it.mark() }, links = refs + webLinksIn(text, refs))
}

/** Lines that are read together: a block of code, a table or 1 line. */
private class Block(val lines: List<IntRange>, val ticks: String? = null, val isClosed: Boolean = false) {
    val range get() = lines.first().first..lines.last().last
}

private fun blocksOf(text: String): List<Block> {
    val all = buildList {
        var start = 0
        while (start <= text.length) {
            val end = text.indexOf('\n', start).let { if (it == -1) text.length else it }
            add(start until end)
            start = end + 1
        }
    }
    fun hasBar(i: Int): Boolean {
        for (at in all[i]) if (text[at] == '|') return true
        return false
    }
    fun ticksOf(i: Int) = if (text.mayBeFence(all[i])) fence.find(text.substring(all[i]))?.groupValues?.get(1) else null

    return buildList {
        var i = 0
        while (i < all.size) {
            val ticks = ticksOf(i)
            val block = when {
                ticks != null -> {
                    val closing = (i + 1 until all.size).find { at ->
                        text.mayBeFence(all[at]) && text.substring(all[at]).trim().let { it.length >= ticks.length && it.all(ticks[0]::equals) }
                    }
                    Block(all.subList(i, (closing ?: all.lastIndex) + 1), ticks, isClosed = closing != null)
                }
                i + 1 < all.size && hasBar(i) && hasBar(i + 1) && tableLine.matches(text.substring(all[i + 1])) ->
                    Block(all.subList(i, (i until all.size).find { !hasBar(it) || ticksOf(it) != null } ?: all.size))
                else -> Block(all.subList(i, i + 1))
            }
            add(block)
            i += block.lines.size
        }
    }
}

private fun String.mayBeFence(line: IntRange): Boolean {
    for (at in line) if (!this[at].isWhitespace()) return this[at] == '`' || this[at] == '~'
    return false
}

/** The whole blocks that [from]..[to] touches. */
fun blocksAround(text: String, from: Int, to: Int): IntRange {
    val touched = blocksOf(text).filter { it.range.last + 1 >= from && it.range.first <= to }
    return touched.first().range.first..touched.last().range.last + 1
}

/** What has to be read again in [after], where [start]..[newEnd] took the place of [start]..[end] in [before]. */
fun changedBlocks(before: String, after: String, start: Int, end: Int, newEnd: Int): IntRange {
    fun fences(text: String, to: Int) = linesAround(text, start, to).let { text.substring(it.first, it.last) }
        .lineSequence().any { it.mayBeFence(it.indices) && ("```" in it || "~~~" in it) }

    if (fences(before, end) || fences(after, newEnd)) return 0..after.length

    // the line above is the head of a table if this one is made its second
    fun around(text: String, to: Int) = blocksAround(text, maxOf(linesAround(text, start, to).first - 1, 0), to)
    val old = around(before, end)
    val new = around(after, newEnd)
    return minOf(old.first, new.first)..maxOf(old.last + after.length - before.length, new.last)
}

fun markdownMarked(text: String): Marked = Marking(text).run()

private fun Ref.mark() = Mark(range, label, isAlways = true)

private class Marking(private val text: String) {
    private val refs = refsIn(text)
    private val signs = refs.mapTo(mutableListOf()) { it.mark() }
    private val styled = mutableListOf<Styled>()
    private val links = refs.toMutableList<Link>()
    private val lines = mutableListOf<OwnLine>()

    /** Where an address is no link of its own. */
    private val taken = refs.mapTo(mutableListOf()) { it.range }

    fun run(): Marked {
        blocksOf(text).forEach { block ->
            when {
                block.ticks != null -> codeBlock(block)
                block.lines.size > 1 -> table(block.lines)
                else -> line(block.lines.single())
            }
        }

        links += webLinksIn(text).filter { link -> taken.none { link.range.first in it } }
        return Marked(text, signs.sortedWith(bySource), styled, links, lines)
    }

    private fun codeBlock(block: Block) {
        signs += Mark(block.lines.first())
        if (block.isClosed) signs += Mark(block.lines.last())
        styled += Styled(block.range, Look.CodeBlock)
        taken += block.range
    }

    private fun table(rows: List<IntRange>) {
        val range = rows.first().first..rows.last().last
        styled += Styled(range, Look.Table)
        signs += Mark(rows[1], EM, Drawn.Line)

        val cells = rows.filter { it != rows[1] }.map(::cellsOf)
        cells.flatten().forEach { inline(it.first, it.last + 1) }

        val columns = cells.maxOf { it.size }
        val widths = List(columns) { column -> cells.maxOf { row -> row.getOrNull(column)?.let(::shownLength) ?: 0 } }
        val isPadded = widths.sum() + 3 * (columns - 1) <= MAX_TABLE_CHARS

        cells.forEach { row ->
            row.forEachIndexed { column, cell ->
                if (!isPadded || column == row.lastIndex) return@forEachIndexed
                val end = cell.last + 1
                signs += Mark(end until end, " ".repeat(widths[column] - shownLength(cell)))
            }
        }
    }

    /** Without the spaces around them. The bars at both ends of the row are not shown. */
    private fun cellsOf(row: IntRange): List<IntRange> {
        val bars = row.filter { text[it] == '|' && text.getOrNull(it - 1) != '\\' && refs.none { ref -> it in ref.range } }
        val start = row.first { !text[it].isWhitespace() }
        val end = row.last { !text[it].isWhitespace() } + 1

        val from = if (start in bars) start + 1 else start
        val to = if (end - 1 in bars && end - 1 >= from) end - 1 else end
        if (from > row.first) signs += Mark(row.first until from)
        if (to <= row.last) signs += Mark(to..row.last)

        val edges = listOf(from - 1) + bars.filter { it in from until to } + to
        return edges.zipWithNext { before, after ->
            val content = (before + 1 until after).filter { !text[it].isWhitespace() }
            val cell = if (content.isEmpty()) before + 1 until before + 1 else content.first()..content.last()

            signs += Mark(before + 1 until cell.first, if (before < from) "" else " ")
            signs += Mark(cell.last + 1 until after, if (after == to) "" else " ")
            cell
        }
    }

    private fun shownLength(cell: IntRange) = cell.count() - signs.sumOf {
        if (!it.range.isEmpty() && it.range.first in cell) it.range.count() - it.shown.length else 0
    }

    private fun line(range: IntRange) {
        val content = text.substring(range)
        if (content.isBlank()) return
        if (line.matches(content)) {
            signs += Mark(range, EM, Drawn.Line)
            return
        }

        val start = heading.find(content)?.let { heading(range, it) }
            ?: quote.find(content)?.let { quoted(range, it) }
            ?: item.find(content)?.let { item(range, it) }
            ?: 0
        inline(range.first + start, range.last + 1)
    }

    private fun heading(range: IntRange, found: MatchResult): Int {
        val look = when (found.groupValues[1].length) {
            1 -> Look.Title
            2 -> Look.Heading
            else -> Look.Subheading
        }
        signs += Mark(range.first..range.first + found.range.last)
        styled += Styled(range, look)
        lines += OwnLine(range, look)
        return found.value.length
    }

    private fun quoted(range: IntRange, found: MatchResult): Int {
        val depth = found.value.count { it == '>' }
        signs += Mark(range.first..range.first + found.range.last, EM.repeat(depth), Drawn.Quote)
        lines += OwnLine(range, indent = depth * EM_WITH_SPACING)
        return found.value.length
    }

    private fun item(range: IntRange, found: MatchResult): Int {
        val (padding, number, tick) = found.destructured
        val level = padding.sumOf { if (it == '\t') TAB else 1 } / SPACES_PER_LEVEL
        val start = range.first + padding.length
        val end = range.first + found.range.last

        if (padding.isNotEmpty()) signs += Mark(range.first until start, EM.repeat(level))
        val drawn = when {
            tick.isBlank() && tick.isNotEmpty() -> Drawn.Open
            tick.isNotEmpty() -> Drawn.Done
            else -> Drawn.Bullet
        }
        val width = when {
            tick.isNotEmpty() -> 1.56f
            number.isNotEmpty() -> 0.6f * number.length + 0.6f
            else -> EM_WITH_SPACING
        }
        // a letter that is half as wide keeps the text away from the box
        if (tick.isNotEmpty()) signs += Mark(start until end, EM, drawn) else if (number.isEmpty()) signs += Mark(start..end, EM, drawn)
        if (tick.isNotEmpty()) signs += Mark(end..end, "\u2002")

        lines += OwnLine(range, indent = level * EM_WITH_SPACING + width)
        return found.value.length
    }

    private fun inline(from: Int, to: Int) {
        val found = inline.matcher(text.substring(from, to))

        while (found.find()) {
            val start = from + found.start()
            val end = from + found.end()

            fun around(length: Int, look: Look) {
                signs += Mark(start until start + length)
                signs += Mark(end - length until end)
                styled += Styled(start + length until end - length, look)
                if (look != Look.Code) inline(start + length, end - length)
            }

            when (text[start]) {
                '\\' -> signs += Mark(start..start)
                '`' -> {
                    taken += start until end
                    around(found.group("ticks").orEmpty().length, Look.Code)
                }
                '!', '[' -> if (!text.startsWith("[[", start)) link(start, end)
                '~' -> around(2, Look.Struck)
                '*', '_' -> if (text[start + 1] == text[start]) around(2, Look.Bold) else around(1, Look.Italic)
            }
        }
    }

    private fun link(start: Int, end: Int) {
        val middle = text.indexOf("](", start)
        val target = text.substring(middle + 2, end - 1).trim().substringBefore(' ')
        if (!webTarget.matches(target)) return

        val label = text.indexOf('[', start) + 1
        signs += Mark(start until label)
        signs += Mark(middle until end)
        links += WebLink(label until middle, if (target.startsWith("www.", ignoreCase = true)) "https://$target" else target)
        taken += start until end
        inline(label, middle)
    }
}

/**
 * For a field, which can only draw something on letters: without the signs that have none.
 * They are in tables, and what they show is on the bar next to them.
 */
fun Marked.signsOnLetters(): List<Mark> = buildList {
    var waiting = ""
    var at = 0
    fun flush() {
        if (waiting.isNotEmpty()) add(Mark(at..at, waiting + text[at]))
        waiting = ""
    }

    signs.forEach { sign ->
        if (sign.range.first != at) flush()
        at = sign.range.first
        when {
            !sign.range.isEmpty() -> add(sign)
            sign.shown.isEmpty() -> {}
            text.getOrNull(at) == '|' -> waiting += sign.shown
            else -> {
                val bar = if (lastOrNull()?.range?.last == at - 1) removeAt(lastIndex) else Mark(at - 1..at - 1, text[at - 1].toString())
                add(bar.copy(shown = bar.shown + sign.shown))
            }
        }
    }
    flush()
}

/** [text] is what is seen of [marked]: its signs are replaced. */
class Shown(val text: String, val marked: Marked, private val starts: IntArray) {
    val looks by lazy {
        Looks(
            styled = marked.styled.map { it.copy(range = range(it.range)) }.filterNot { it.range.isEmpty() },
            lines = marked.lines.map { it.copy(range = range(it.range)) },
            drawn = marked.signs.mapNotNull { sign -> sign.drawn?.let { Drawing(letters(sign), it) } },
        )
    }

    /** Where [offset] of the source is. */
    fun offset(offset: Int): Int {
        val i = marked.signs.binarySearch { if (it.range.first < offset) -1 else 1 }.inv() - 1
        if (i < 0) return offset

        val (range, shown) = marked.signs[i]
        val end = range.last + 1
        return starts[i] + if (offset >= end) shown.length + offset - end else minOf(offset - range.first, shown.length)
    }

    fun range(range: IntRange): IntRange = offset(range.first) until offset(range.last + 1)

    private fun letters(sign: Mark): IntRange = offset(sign.range.first).let { it until it + sign.shown.length }
}

/** The lines that [from]..[to] touches. */
fun linesAround(text: CharSequence, from: Int, to: Int): IntRange {
    val start = if (from == 0) 0 else text.lastIndexOf('\n', from - 1) + 1
    val end = text.indexOf('\n', to).let { if (it == -1) text.length else it }
    return start..end
}

fun Marked.shown(): Shown {
    val starts = IntArray(signs.size)
    val shown = StringBuilder()
    var end = 0

    signs.forEachIndexed { i, sign ->
        shown.append(text, end, sign.range.first)
        starts[i] = shown.length
        shown.append(sign.shown)
        end = sign.range.last + 1
    }
    return Shown(shown.append(text, end, text.length).toString(), this, starts)
}

private val blankLines = Regex("""(?<=\n)(?:[ \t]*\n)+""")

/** For the stream: also without the lines of a code block that only hold its signs and, if it is [dense], without blank lines. */
fun Marked.rendered(dense: Boolean): Rendered {
    val codeBlocks = styled.filter { it.look == Look.CodeBlock }
    val hidden = signs.map { sign ->
        val block = codeBlocks.find { sign.range.first in it.range }
        val start = if (block != null && sign.range.first > block.range.first) sign.range.first - 1 else sign.range.first
        val end = if (block != null && start == block.range.first) minOf(sign.range.last + 1, text.lastIndex) else sign.range.last
        sign.copy(range = start..end)
    }
    val blank = if (dense) blankLines.findAll(text).map { Mark(it.range) }.toList() else emptyList()

    // an empty line in front of a fence, or a fence behind a fence, share a line break
    var free = 0
    val apart = (hidden + blank).sortedWith(bySource).map { sign ->
        val start = maxOf(sign.range.first, free)
        free = maxOf(start, sign.range.last + 1)
        sign.copy(range = start until free)
    }

    val shown = Marked(text, apart, styled, links, lines).shown()
    if (shown.text.isBlank() && shown.looks.drawn.isEmpty()) return Rendered(text, Looks(), emptyList())

    return Rendered(
        text = shown.text,
        looks = shown.looks,
        links = links.map { link ->
            when (link) {
                is Ref -> link.copy(range = shown.range(link.range))
                is WebLink -> link.copy(range = shown.range(link.range))
            }
        },
    )
}

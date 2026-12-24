package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import android.text.Editable
import android.text.SpanWatcher
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.UpdateLayout
import java.util.IdentityHashMap

/**
 * Android breaks the lines again for each span that comes, goes or is only pushed on by a letter in front of it.
 * Here a [NoteSpan] never does that: whoever changes some calls [breakLines] once.
 */
internal class NoteText(source: CharSequence) : SpannableStringBuilder(source) {
    private var layout: LayoutWatcher? = null

    override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {
        if (what !is SpanWatcher || what !is TextWatcher || what.javaClass.name != "android.text.DynamicLayout\$ChangeWatcher") {
            return super.setSpan(what, start, end, flags)
        }
        layout?.let(::removeSpan)
        layout = LayoutWatcher(what, what).also { super.setSpan(it, start, end, flags) }
    }

    fun breakLines(start: Int, end: Int) {
        layout?.onSpanAdded(this, Lines, start, end)
    }

    object Factory : Editable.Factory() {
        override fun newEditable(source: CharSequence) = source as? NoteText ?: NoteText(source)
    }

    private object Lines : UpdateLayout
}

private class LayoutWatcher(private val spans: SpanWatcher, texts: TextWatcher) : SpanWatcher, TextWatcher by texts {
    override fun onSpanAdded(text: Spannable, what: Any, start: Int, end: Int) {
        if (what !is NoteSpan) spans.onSpanAdded(text, what, start, end)
    }

    override fun onSpanRemoved(text: Spannable, what: Any, start: Int, end: Int) {
        if (what !is NoteSpan) spans.onSpanRemoved(text, what, start, end)
    }

    override fun onSpanChanged(text: Spannable, what: Any, oldStart: Int, oldEnd: Int, start: Int, end: Int) {
        if (what !is NoteSpan) spans.onSpanChanged(text, what, oldStart, oldEnd, start, end)
    }
}

/** Only for [NoteText] to copy, which is quick only with sorted spans that are not searched for one by one. */
internal class PlacedText(text: String, spans: List<Placed>) : Spanned, CharSequence by text {
    private val placed = spans.associateByTo(IdentityHashMap()) { it.span as Any }
    private val all = spans.sortedBy { it.start }.map { it.span }.toTypedArray<Any>()

    @Suppress("UNCHECKED_CAST")
    override fun <T> getSpans(start: Int, end: Int, type: Class<T>) = all as Array<T>
    override fun getSpanStart(span: Any) = placed[span]?.start ?: -1
    override fun getSpanEnd(span: Any) = placed[span]?.end ?: -1
    override fun getSpanFlags(span: Any) = placed[span]?.flags ?: 0
    override fun nextSpanTransition(start: Int, limit: Int, type: Class<*>?) = limit
}

/** Cuts between lines, never inside of a span. */
internal fun partsOf(text: String, spans: List<Placed>, size: Int): List<PlacedText> = buildList {
    var from = 0
    do {
        var to = from
        do {
            val end = text.indexOf('\n', maxOf(to, from + size))
            to = if (end < 0) text.length else end + 1
        } while (spans.any { it.start < to && to < it.end })

        val inside = spans.filter { it.start in from until to }.map { it.copy(start = it.start - from, end = it.end - from) }
        add(PlacedText(text.substring(from, to), inside))
        from = to
    } while (from < text.length)
}

package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Link
import io.github.leonhardweiler.diffusion.data.index.Look
import io.github.leonhardweiler.diffusion.data.index.blocksAround
import io.github.leonhardweiler.diffusion.data.index.changedBlocks
import io.github.leonhardweiler.diffusion.data.index.linesAround
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextEdit
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.replacementBetween
import kotlin.math.abs

private const val SELECTION_ALPHA = 0.35f

/** More letters than a screen shows, and few enough for one frame. */
private const val PART_CHARS = 3000

/** Where somebody writes. */
private object Written

/**
 * The text in here is the text of the file: the signs are only drawn as something else, except in the line that is written.
 * Until the text was tapped it has no [caret]: it can have the focus, and so the keyboard, but takes no input.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class NoteEditText(
    context: Context,
    private val vm: TextVM,
    private val ink: NoteInk,
    caret: Int?,
    targets: Set<String>,
    words: List<String>,
    private val scroll: NoteScroll,
) : EditText(ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_DayNight)) {
    var onLink: (Link) -> Unit = {}
    var onCaret: (Int) -> Unit = {}

    var targets = targets
        set(value) {
            if (field == value) return
            field = value
            fill()
            render(0..content.text.length)
        }

    var words = words
        set(value) {
            if (field == value) return
            field = value
            fill()
            render(0..content.text.length)
        }

    private val content = vm.content
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var down = Offset.Zero
    private var hasCaret = caret != null
    private var isReady = false
    private var isTouched = false
    private var isChanging = false
    private var isOwnEdit = false
    private var isFilling = false
    private var seenCaret = -1

    /** What of the text is not in the field yet. Nobody can write before all of it is. */
    private val rest = ArrayDeque<CharSequence>()

    init {
        setEditableFactory(NoteText.Factory)
        background = null
        gravity = Gravity.TOP
        includeFontPadding = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_FLAG_NO_FULLSCREEN
        isCursorVisible = hasCaret

        setTextColor(ink.text.toArgb())
        highlightColor = ink.accent.copy(alpha = SELECTION_ALPHA).toArgb()
        textCursorDrawable = GradientDrawable().apply {
            setSize(with(ink.density) { 2.dp.roundToPx() }, 0)
            setColor(ink.accent.toArgb())
        }
        listOf(textSelectHandle, textSelectHandleLeft, textSelectHandleRight)
            .forEach { handle: Drawable? -> handle?.mutate()?.setTint(ink.accent.toArgb()) }
    }

    /** Needs the size and the spacing of the letters. */
    fun open(caret: Int?) {
        val spans = spansOf(vm.marked(content.text), 0, null, targets, words, em(), ink)
        rest += partsOf(content.text, spans, PART_CHARS)
        setText(NoteText(rest.removeFirst()), BufferType.EDITABLE)
        if (caret != null || scroll.top > 0 || words.isNotEmpty()) fill()
        else Looper.myQueue().addIdleHandler {
            fillPart()
            rest.isNotEmpty()
        }
        setSelection((caret ?: 0).coerceAtMost(length()))

        filters = arrayOf(InputFilter { _, _, _, old, start, end ->
            if (hasCaret && rest.isEmpty() || isOwnEdit) null else old.substring(start, end)
        })
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) {
                isChanging = true
            }

            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(text: Editable) {
                isChanging = false
                if (!isFilling) textChanged(text.toString())
            }
        })
        isReady = true
        content.changed(content.text, TextRange(selectionStart, selectionEnd))
    }

    private fun fill() {
        while (rest.isNotEmpty()) fillPart()
    }

    private fun fillPart() {
        val part = rest.removeFirstOrNull() ?: return
        isFilling = true
        isOwnEdit = true
        editableText.append(part)
        isOwnEdit = false
        isFilling = false
    }

    private fun em() = paint.measureText("\u2003") / (1 + letterSpacing)

    fun edit(edit: TextEdit, movesCaret: Boolean) {
        fill()
        val wasOwnEdit = isOwnEdit
        isOwnEdit = true
        editableText.replace(edit.start, edit.end, edit.text)
        if (movesCaret) setSelection(edit.start + edit.text.length)
        isOwnEdit = wasOwnEdit
    }

    private fun textChanged(after: String) {
        val before = content.text

        if (!isOwnEdit && selectionStart == selectionEnd) {
            vm.continued(before, after, selectionStart)?.let { return edit(it, movesCaret = true) }
        }

        val (start, end, text) = replacementBetween(before, after)
        content.changed(after, TextRange(selectionStart, selectionEnd))
        render(moveWritten() + listOf(changedBlocks(before, after, start, end, start + text.length)))
        scrollTo(0, scrollY.coerceIn(0, maxScroll()))
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        if (!isReady || isChanging) return

        if (start == end) {
            editableText.getSpans(start, end, GoneSpan::class.java).forEach {
                val from = editableText.getSpanStart(it)
                val to = editableText.getSpanEnd(it)
                if (it.isAlways && start in from + 1 until to) return setSelection(if (content.selection.end <= from) to else from)
            }
        }
        content.changed(content.text, TextRange(start, end))
        if (hasCaret || !isOwnEdit) onCaret(end)
        if (!isTouched) render(moveWritten())
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previous: Rect?) {
        // the focus puts the caret at the end of a text without a layout
        val caret = selectionStart to selectionEnd
        super.onFocusChanged(focused, direction, previous)
        if (!isReady) return
        if (focused) setSelection(caret.first, caret.second)
        render(moveWritten())
    }

    private fun written(): IntRange? =
        editableText.getSpanStart(Written).takeIf { it >= 0 }?.let { it..editableText.getSpanEnd(Written) }

    /** Returns the lines that were and are written, if they are others now. While a range is selected nothing moves. */
    private fun moveWritten(): List<IntRange> {
        val old = written()
        val new = when {
            !isFocused || !hasCaret -> null
            selectionStart != selectionEnd -> return emptyList()
            else -> linesAround(content.text, selectionStart, selectionStart)
        }
        if (old == new) return emptyList()

        if (new == null) editableText.removeSpan(Written)
        else editableText.setSpan(Written, new.first, new.last, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        return listOfNotNull(old, new)
    }

    private fun render(touched: List<IntRange>) =
        touched.map { blocksAround(content.text, it.first, it.last) }.distinct().forEach(::render)

    private fun render(range: IntRange) {
        val text = editableText
        val old = text.getSpans(range.first, range.last, NoteSpan::class.java)
            .associateByTo(HashMap()) { it to (text.getSpanStart(it) to text.getSpanEnd(it)) }

        val marked = vm.marked(content.text.substring(range.first, range.last))
        val new = spansOf(marked, range.first, written(), targets, words, em(), ink)
            .filter { old.remove(it.span to (it.start to it.end)) == null }

        if (old.isEmpty() && new.isEmpty()) return

        old.values.forEach(text::removeSpan)
        new.forEach { text.setSpan(it.span, it.start, it.end, it.flags) }

        val height = layout?.height
        (text as NoteText).breakLines(range.first, range.last)
        if (layout?.height != height) requestLayout()
        invalidate()
    }

    override fun onTextContextMenuItem(id: Int) =
        super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)

    /** Its red lines would lie under names and code. */
    override fun isSuggestionsEnabled() = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        fill()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) down = Offset(event.x, event.y)
        val isTap = event.actionMasked == MotionEvent.ACTION_UP &&
            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() &&
            abs(event.x - down.x) < slop && abs(event.y - down.y) < slop

        val tapped = if (isTap) actionAt(event.x, event.y) else null
        if (tapped != null) {
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.onTouchEvent(cancel)
            cancel.recycle()
            tapped()
            return true
        }

        // the lines stay as they are until Android has found the letter under the finger
        isTouched = true
        val isHandled = super.onTouchEvent(event)
        isTouched = false

        if (isTap && !hasCaret) {
            hasCaret = true
            isCursorVisible = true
            onCaret(selectionEnd)
        }
        if (isReady) render(moveWritten())
        return isHandled
    }

    /** A link leads somewhere and a box can be ticked only where nobody writes. */
    private fun actionAt(x: Float, y: Float): (() -> Unit)? {
        val layout = layout ?: return null
        val at = Offset(x - totalPaddingLeft, y - totalPaddingTop + scrollY)
        if (at.y < 0 || at.y > layout.height) return null

        val line = layout.getLineForVertical(at.y.toInt())
        val start = layout.getLineStart(line)
        val end = layout.getLineVisibleEnd(line)
        if (written()?.let { start in it } == true) return null

        val text = editableText
        fun rightOf(span: NoteSpan) = layout.getPrimaryHorizontal(text.getSpanEnd(span))

        val edge = with(ink.density) { 8.dp.toPx() }
        text.getSpans(start, end, SignSpan::class.java)
            .find { (it.drawn == Drawn.Open || it.drawn == Drawn.Done) && at.x < rightOf(it) + edge }
            ?.let { box -> return { vm.toggleBox(text.getSpanStart(box) until text.getSpanEnd(box)) } }

        if (at.x > layout.getLineRight(line)) return null
        val letter = layout.getOffsetForHorizontal(line, at.x)
        return text.getSpans(letter, letter, LinkSpan::class.java).firstOrNull()?.let { { onLink(it.link) } }
    }

    override fun onDraw(canvas: Canvas) {
        drawCodeBlocks(canvas)
        super.onDraw(canvas)
    }

    private fun drawCodeBlocks(canvas: Canvas) {
        val layout = layout ?: return
        val first = layout.getLineStart(layout.getLineForVertical(scrollY))
        val last = layout.getLineEnd(layout.getLineForVertical(scrollY + height))
        val blocks = editableText.getSpans(first, last, LookSpan::class.java).filter { it.look == Look.CodeBlock }
        if (blocks.isEmpty()) return

        drawOn(canvas, ink.density) {
            val edge = 8.dp.toPx()
            blocks.forEach {
                val top = layout.getLineTop(layout.getLineForOffset(editableText.getSpanStart(it)))
                val bottom = layout.getLineBottom(layout.getLineForOffset(editableText.getSpanEnd(it)))
                drawRoundRect(
                    color = ink.text.copy(alpha = CODE_ALPHA),
                    topLeft = Offset(totalPaddingLeft - edge, (totalPaddingTop + top).toFloat()),
                    size = Size(layout.width + 2 * edge, (bottom - top).toFloat()),
                    cornerRadius = CornerRadius(edge),
                )
            }
        }
    }

    fun maxScroll() = maxOf((layout?.height ?: 0) + totalPaddingTop + totalPaddingBottom - height, 0)

    override fun onScrollChanged(left: Int, top: Int, oldLeft: Int, oldTop: Int) {
        super.onScrollChanged(left, top, oldLeft, oldTop)
        if (isReady) scroll.top = top
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!changed) return

        seenCaret = -1
        val hit = if (!hasCaret && scroll.top == scroll.hit) firstHit() else null
        scrollTo(0, (hit ?: scroll.top).coerceIn(0, maxScroll()))
        if (hit != null) scroll.hit = scrollY
    }

    /** Where the first of [words] is a line below the edge, or null if it can be seen without scrolling. */
    private fun firstHit(): Int? {
        val layout = layout ?: return null
        val hit = editableText.getSpans(0, length(), HitSpan::class.java).minOfOrNull(editableText::getSpanStart) ?: return null
        val line = layout.getLineForOffset(hit)
        return if (layout.getLineBottom(line) + totalPaddingTop <= height) null else layout.getLineTop(maxOf(line - 1, 0))
    }

    /** All of the field is on the screen. Compose would scroll the text once more for it. */
    override fun requestRectangleOnScreen(rectangle: Rect?, immediate: Boolean) = false

    /** Android calls it for every change and every layout, also if somebody has scrolled away from the caret or only reads. */
    override fun bringPointIntoView(offset: Int): Boolean {
        if (isReady && (!hasCaret || offset == seenCaret)) return false
        if (!isLayoutRequested) seenCaret = offset
        return super.bringPointIntoView(offset)
    }
}

internal class NoteScroll(var top: Int, var hit: Int)

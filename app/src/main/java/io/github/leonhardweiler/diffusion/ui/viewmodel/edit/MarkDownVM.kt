package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

import androidx.compose.foundation.text.input.InputTransformation
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.index.markdownMarked

class MarkDownVM(note: Note) : TextVM(note) {
    override val mark = ::markdownMarked

    override val inputTransformation = InputTransformation {
        if (!selection.collapsed) return@InputTransformation

        val edit = markdownSmartEdit(originalText, asCharSequence(), selection.start)
            ?: return@InputTransformation

        replace(edit.start, edit.end, edit.text)
        placeCursorBeforeCharAt(edit.start + edit.text.length)
    }
}

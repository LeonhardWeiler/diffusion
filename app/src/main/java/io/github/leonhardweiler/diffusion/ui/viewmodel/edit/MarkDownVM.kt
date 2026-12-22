package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.ui.viewmodel.viewModelFactory

class MarkDownVM(note: Note) : TextVM(note) {
    override val inputTransformation = InputTransformation {
        if (!selection.collapsed) return@InputTransformation

        val edit = markdownSmartEdit(originalText, asCharSequence(), selection.start)
            ?: return@InputTransformation

        replace(edit.start, edit.end, edit.text)
        placeCursorBeforeCharAt(edit.start + edit.text.length)
    }

    fun toggleCheckBox(nodeStart: Int, nodeEnd: Int) {
        val text = content.text

        val open = text.indexOf('[', nodeStart)
        if (open == -1 || open >= nodeEnd) return

        val close = text.indexOf(']', open)
        if (close == -1 || close > nodeEnd) return

        val checked = text.substring(open + 1, close).trim().equals("x", ignoreCase = true)

        content.edit { replace(open + 1, close, if (checked) " " else "x") }
        saveNow()
    }
}

@Composable
fun newMarkDownVM(note: Note): MarkDownVM =
    viewModel<MarkDownVM>(factory = viewModelFactory { MarkDownVM(note) })

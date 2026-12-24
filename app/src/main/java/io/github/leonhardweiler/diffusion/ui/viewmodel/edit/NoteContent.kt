package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange

/** The text of an open note. While a field shows it, the field changes it and reports back. */
class NoteContent(text: String) {
    var text by mutableStateOf(text)
        private set

    var selection by mutableStateOf(TextRange.Zero)
        private set

    var field: ((edit: TextEdit, movesCaret: Boolean) -> Unit)? = null

    /** With [movesCaret] the caret goes behind the new text. */
    fun edit(edit: TextEdit, movesCaret: Boolean = false) {
        val field = field
        if (field == null) text = text.replaceRange(edit.start, edit.end, edit.text)
        else field(edit, movesCaret)
    }

    fun changed(text: String, selection: TextRange) {
        this.text = text
        this.selection = selection
    }
}

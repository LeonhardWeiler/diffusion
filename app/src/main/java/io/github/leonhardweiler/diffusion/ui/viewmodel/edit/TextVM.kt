package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.ui.viewmodel.viewModelFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Instant

private const val SAVE_DEBOUNCE_MS = 500L

private const val CHEAP_NOTE_CHARS = 16 * 1024

private const val MAX_SAVE_DEBOUNCE_MS = 3_000L

internal fun saveDelayMillis(length: Int): Long {
    if (length <= CHEAP_NOTE_CHARS) return SAVE_DEBOUNCE_MS

    return (SAVE_DEBOUNCE_MS * length / CHEAP_NOTE_CHARS)
        .coerceAtMost(MAX_SAVE_DEBOUNCE_MS)
}

open class TextVM(private val openedNote: Note) : ViewModel() {
    private val repo = MyApp.appModule.activeRepo
    private val storageManager = repo.storageManager
    private val prefs = MyApp.appModule.appPreferences

    @Volatile
    private var savedNote = openedNote

    val fileName = openedNote.fileName

    val content = TextFieldState(openedNote.content, TextRange(0))

    open val inputTransformation: InputTransformation? = null

    private val _isReading =
        mutableStateOf(prefs.opensInReadingMode(repo.id, openedNote.relativePath))
    val isReading: State<Boolean> get() = _isReading

    init {
        viewModelScope.launch {
            snapshotFlow { content.text }.collectLatest {
                delay(saveDelayMillis(it.length))
                saveNow()
            }
        }
    }

    fun setReadOnlyMode(value: Boolean) {
        _isReading.value = value

        viewModelScope.launch {
            prefs.setReadingMode(repo.id, openedNote.relativePath, value)
        }
    }

    fun saveNow() {
        val text = content.text
        if (text.contentEquals(savedNote.content)) return

        val restored = text.contentEquals(openedNote.content)
        val previous = savedNote
        val note = Note.new(
            relativePath = openedNote.relativePath,
            content = text.toString(),
            lastModifiedTimeMillis = if (restored) {
                openedNote.lastModifiedTimeMillis
            } else {
                Instant.now().toEpochMilli()
            },
            id = openedNote.id,
        )

        savedNote = note

        storageManager.startWrite {
            storageManager.updateNote(note).onFailure {
                // still unsaved, so leaving the note tries again
                if (savedNote === note) savedNote = previous
            }

            if (restored) storageManager.refreshChangeState()
        }
    }

    override fun onCleared() {
        saveNow()
    }
}

@Composable
fun newEditViewModel(note: Note): TextVM =
    viewModel<TextVM>(factory = viewModelFactory { TextVM(note) })


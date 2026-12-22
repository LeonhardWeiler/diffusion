package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.manager.ExtensionType
import io.github.leonhardweiler.diffusion.manager.extensionType
import io.github.leonhardweiler.diffusion.manager.git.mergeTexts
import io.github.leonhardweiler.diffusion.ui.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant

private const val SAVE_DEBOUNCE_MS = 500L

private const val CHEAP_NOTE_CHARS = 16 * 1024

private const val MAX_SAVE_DEBOUNCE_MS = 3_000L

internal fun saveDelayMillis(length: Int): Long {
    if (length <= CHEAP_NOTE_CHARS) return SAVE_DEBOUNCE_MS

    return (SAVE_DEBOUNCE_MS * length / CHEAP_NOTE_CHARS)
        .coerceAtMost(MAX_SAVE_DEBOUNCE_MS)
}

open class TextVM(private var openedNote: Note) : ViewModel() {
    private val repo = MyApp.appModule.activeRepo
    private val storageManager = repo.storageManager
    private val prefs = MyApp.appModule.appPreferences

    private val saving = Mutex()

    /** What [content] was typed on top of. */
    private var savedText = openedNote.content

    val fileName = openedNote.fileName

    val content = TextFieldState(openedNote.content, TextRange(0))

    private val _takenOver = mutableIntStateOf(0)

    /** Counts the times a sync changed [content]. */
    val takenOver: IntState get() = _takenOver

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

        viewModelScope.launch {
            repo.noteIndex.state.map { it.reads }.distinctUntilChanged().drop(1).collect { saveNow() }
        }
    }

    fun setReadOnlyMode(value: Boolean) {
        _isReading.value = value

        viewModelScope.launch {
            prefs.setReadingMode(repo.id, openedNote.relativePath, value)
        }
    }

    /** Also brings in what a sync wrote into the file. */
    fun saveNow() {
        storageManager.startWrite {
            withContext(Dispatchers.Main) { saving.withLock { save() } }
        }
    }

    /** [move] returns the new paths of what it moved. What is typed meanwhile goes to the new one. */
    fun moveWith(move: suspend () -> Map<String, String>, onMoved: (relativePath: String) -> Unit) {
        storageManager.startWrite {
            withContext(Dispatchers.Main) {
                saving.withLock {
                    save()

                    move()[openedNote.relativePath]?.let { path ->
                        openedNote = Note(
                            relativePath = path,
                            content = openedNote.content,
                            lastModifiedTimeMillis = openedNote.lastModifiedTimeMillis,
                            id = openedNote.id,
                        )
                        onMoved(path)
                    }
                }
            }
        }
    }

    private suspend fun save() {
        val text = content.text.toString()
        val restored = text == openedNote.content
        val typed = text != savedText

        val note = openedNote.copy(
            content = text,
            lastModifiedTimeMillis = if (restored) {
                openedNote.lastModifiedTimeMillis
            } else {
                Instant.now().toEpochMilli()
            },
        )

        val stored = withContext(Dispatchers.IO) { storageManager.updateNote(note, base = savedText) }
            .getOrElse { return }

        savedText = stored.content

        if (stored.content != text) {
            openedNote = stored
            takeOver(mergeTexts(base = text, ours = content.text.toString(), theirs = stored.content))
        }

        if (typed && restored) withContext(Dispatchers.IO) { storageManager.refreshChangeState() }
    }

    private fun takeOver(text: String) {
        val edit = replacementBetween(content.text, text)
        content.edit { replace(edit.start, edit.end, edit.text) }
        _takenOver.intValue++
    }

    override fun onCleared() {
        saveNow()
    }
}

/** Null while the note is read. [onMissing] is called if it cannot be opened. */
@Composable
fun textViewModel(relativePath: String, onMissing: () -> Unit): TextVM? {
    val note by produceState<Note?>(null, relativePath) {
        value = MyApp.appModule.activeRepo.storageManager.openNote(relativePath)
        if (value == null) onMissing()
    }

    return note?.let {
        viewModel<TextVM>(
            factory = viewModelFactory {
                when (extensionType(it.fileExtension().text)) {
                    ExtensionType.Markdown -> MarkDownVM(it)
                    else -> TextVM(it)
                }
            }
        )
    }
}


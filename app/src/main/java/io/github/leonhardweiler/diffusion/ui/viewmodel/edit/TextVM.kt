package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.filesOf
import io.github.leonhardweiler.diffusion.data.index.newDueIn
import io.github.leonhardweiler.diffusion.data.index.splitHead
import io.github.leonhardweiler.diffusion.data.index.taskOf
import io.github.leonhardweiler.diffusion.data.index.withFiles
import io.github.leonhardweiler.diffusion.data.index.withReply
import io.github.leonhardweiler.diffusion.data.index.withTask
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
import java.time.LocalDateTime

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

    val entries = repo.entries

    private val saving = Mutex()

    /** What [text] was typed on top of. */
    private var savedText = openedNote.content

    val fileName = openedNote.fileName

    /** The task, the link and the files, which are in the file but not in [content]. */
    private var head = splitHead(openedNote.content).first

    val openedText = openedNote.content.drop(head.length)

    val content = TextFieldState(openedText, TextRange(0))

    private val _task = mutableStateOf(taskOf(openedNote.content))
    val task: State<Task?> get() = _task

    private var datedText = openedText

    private fun text() = head + content.text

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

    fun setTask(task: Task?) {
        show(withTask(text(), task))
        saveNow()
    }

    fun removeReply() {
        show(withReply(text(), null))
        saveNow()
    }

    /** Returns the names of all files there were. */
    fun detach(fileName: String): List<String> {
        val before = filesOf(text())
        show(withFiles(text(), before - fileName))
        saveNow()
        return before
    }

    private fun show(text: String) {
        val (newHead, body) = splitHead(text)
        head = newHead
        _task.value = taskOf(text)

        val edit = replacementBetween(content.text, body)
        if (edit.start < edit.end || edit.text.isNotEmpty()) {
            content.edit { replace(edit.start, edit.end, edit.text) }
        }
    }

    /** A task moves only if its text names another date than before, not if somebody corrects a typo. */
    private fun followDate() {
        val task = _task.value?.takeUnless { it.isDone } ?: return
        val body = content.text.toString()
        if (body == datedText) return

        newDueIn(datedText, body, LocalDateTime.now())?.let { due ->
            show(withTask(text(), task.copy(due = due)))
            datedText = body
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
        followDate()

        val text = text()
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
            takeOver(mergeTexts(base = text, ours = text(), theirs = stored.content))
        }

        if (typed && restored) withContext(Dispatchers.IO) { storageManager.refreshChangeState() }
    }

    private fun takeOver(text: String) {
        show(text)
        _takenOver.intValue++
    }

    override fun onCleared() {
        saveNow()
    }
}

private class OpeningVM(relativePath: String) : ViewModel() {
    var note by mutableStateOf<Note?>(null)
    var isMissing by mutableStateOf(false)

    init {
        viewModelScope.launch {
            note = MyApp.appModule.activeRepo.storageManager.openNote(relativePath)
            isMissing = note == null
        }
    }
}

/** Null while the note is read. [onMissing] is called if it cannot be opened. */
@Composable
fun textViewModel(relativePath: String, onMissing: () -> Unit): TextVM? {
    val opening = viewModel { OpeningVM(relativePath) }
    LaunchedEffect(opening.isMissing) { if (opening.isMissing) onMissing() }

    return opening.note?.let {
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


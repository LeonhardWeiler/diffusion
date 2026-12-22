package io.github.leonhardweiler.diffusion.ui.viewmodel

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.IndexState
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.entryOf
import io.github.leonhardweiler.diffusion.data.index.joined
import io.github.leonhardweiler.diffusion.data.index.openTasksOf
import io.github.leonhardweiler.diffusion.data.index.rowsOf
import io.github.leonhardweiler.diffusion.data.index.splitHead
import io.github.leonhardweiler.diffusion.data.index.splitTag
import io.github.leonhardweiler.diffusion.data.index.streamOf
import io.github.leonhardweiler.diffusion.data.index.tagOf
import io.github.leonhardweiler.diffusion.data.index.tagged
import io.github.leonhardweiler.diffusion.data.index.tagsOf
import io.github.leonhardweiler.diffusion.data.index.taskOf
import io.github.leonhardweiler.diffusion.data.index.withTask
import io.github.leonhardweiler.diffusion.data.index.writtenAt
import io.github.leonhardweiler.diffusion.data.index.writtenIn
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import io.github.leonhardweiler.diffusion.utils.toResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

private const val TAG = "StreamViewModel"

private const val HEAD_BYTES = 2_000

private const val DRAFT_DEBOUNCE_MS = 500L

class Change(@StringRes val text: Int, val tag: String? = null, val revert: suspend () -> Unit)

class StreamViewModel : ViewModel() {
    private val repo = MyApp.appModule.activeRepo
    private val storageManager = repo.storageManager
    private val appScope = MyApp.appModule.appScope

    val repoName = repo.name

    val syncState = storageManager.syncState
    val hasLocalChanges = storageManager.hasLocalChanges

    fun syncWithRemote() {
        storageManager.announceSyncStart()

        appScope.launch { storageManager.syncWithRemote() }
    }

    val draft = TextFieldState()

    /** Whether the date in the draft was accepted. */
    val isTask: MutableState<Boolean> = mutableStateOf(false)

    /** Out of the field, but not in a file yet. */
    private val sending = mutableStateListOf<String>()

    private fun typed() = withTask(draft.text.toString(), if (isTask.value) Task() else null)

    private fun unsent() = joined(sending + typed())

    private var isDraftLoaded = false

    init {
        viewModelScope.launch {
            putBack(storageManager.draft())
            isDraftLoaded = true

            snapshotFlow { draft.text to isTask.value }.collectLatest { (text, _) ->
                if (text.isBlank()) isTask.value = false
                delay(DRAFT_DEBOUNCE_MS)
                storageManager.saveDraft(::unsent)
            }
        }
    }

    fun saveDraft() {
        if (!isDraftLoaded) return

        appScope.launch { storageManager.saveDraft(::unsent) }
    }

    private fun putBack(text: String) {
        if (text.isBlank()) return
        val all = joined(listOf(text, typed()))

        draft.setTextAndPlaceCursorAtEnd(splitHead(all).second)
        isTask.value = taskOf(all) != null
    }

    /** The draft on the disk holds the text until its file is written. */
    fun send(asTask: Boolean, onSent: (relativePath: String) -> Unit = {}) {
        val text = draft.text.toString().trim()
        if (text.isEmpty() || !isDraftLoaded) return
        val at = LocalDateTime.now()
        val (message, tag) = splitTag(text, tags.value)
        val due = dueIn(message, at)
        val task = if (asTask || isTask.value && due != null) Task(due = due) else null
        val unsent = withTask(text, task)

        _undo.value = null

        sending += unsent
        draft.clearText()
        isTask.value = false

        storageManager.startWrite {
            storageManager.saveDraft(::unsent)
            val sent = storageManager.createMessage(withTask(message, task), at, tag)

            withContext(Dispatchers.Main) {
                if (sent.isFailure) putBack(unsent)
                sending -= unsent
                saveDraft()
                sent.onSuccess(onSent)
            }
        }
    }

    private val _undo = mutableStateOf<Change?>(null)

    /** The last change, until the next one. */
    val undo: State<Change?> get() = _undo

    fun undoLast() {
        val change = _undo.value ?: return
        _undo.value = null

        storageManager.startWrite { withContext(Dispatchers.IO) { change.revert() } }
    }

    fun startTask(relativePath: String, before: Task?, task: Task?) {
        storageManager.startWrite {
            withContext(Dispatchers.IO) { storageManager.changeNote(relativePath) { withTask(it, task) } }
                .onSuccess {
                    withContext(Dispatchers.Main) { taskChanged(relativePath, before, task) }
                }
        }
    }

    fun taskChanged(relativePath: String, before: Task?, task: Task?) {
        _undo.value = Change(
            text = when {
                task == null -> R.string.no_longer_a_task
                before == null -> R.string.now_a_task
                task.isDone != before.isDone -> if (task.isDone) R.string.done else R.string.open_again
                else -> R.string.date_changed
            },
        ) { storageManager.changeNote(relativePath) { withTask(it, before) } }
    }

    // Both return the old paths with the new ones, for [retag].
    fun retagging(relativePath: String, tag: String?) =
        mapOf(relativePath to tagged(relativePath, tag))

    fun renaming(tag: String, newTag: String) = repo.noteIndex.state.value.notes.keys
        .filter { tagOf(it) == tag }
        .associateWith { tagged(it, newTag) }

    suspend fun retag(moves: Map<String, String>): Map<String, String> {
        val made = withContext(Dispatchers.IO) {
            storageManager.moveNotes(moves.filter { (from, to) -> from != to })
        }

        withContext(Dispatchers.Main) {
            made.values.firstOrNull()?.let { path ->
                val tag = tagOf(path)
                val back = made.entries.associate { (from, to) -> to to from }

                _undo.value = Change(if (tag == null) R.string.tag_removed else R.string.tagged_with, tag) {
                    storageManager.moveNotes(back)
                }
            }
        }
        return made
    }

    fun startRetag(moves: Map<String, String>) {
        storageManager.startWrite { retag(moves) }
    }

    private val read = HashMap<String, Pair<Long, Entry>>()

    /** By file name: a new tag changes the folder, not the date. */
    private val undated = HashMap<String, Written>()

    @OptIn(ExperimentalCoroutinesApi::class)
    val rows: StateFlow<List<StreamRow>> = repo.noteIndex.state
        .flatMapLatest(::entriesOf)
        .map(::rowsOf)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The most urgent one first. */
    val openTasks: StateFlow<List<StreamRow.Message>> = rows
        .map(::openTasksOf)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tags: StateFlow<List<String>> = rows
        .map(::tagsOf)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun entriesOf(state: IndexState) = flow {
        val notes = state.notes.values

        suspend fun show() = streamOf(
            dated = notes.mapNotNull { note ->
                (writtenIn(note.fileName) ?: undated[note.fileName])?.let { note to it }
            },
            known = read,
            read = { files -> readHeads(state.rootPath, files).also { read += it } },
            emit = { emit(it) },
        )

        val unknown = notes.filter { writtenIn(it.fileName) == null && it.fileName !in undated }
        if (unknown.isNotEmpty()) {
            show()

            val committed = repo.gitManager.firstCommitTimes(unknown.mapTo(HashSet()) { it.fileName })
            unknown.forEach {
                undated[it.fileName] = writtenAt(committed[it.fileName] ?: it.lastModifiedTimeMillis)
            }
        }

        show()
    }

    private suspend fun readHeads(
        rootPath: String,
        files: List<Pair<NoteHeader, Written>>,
    ): Map<String, Pair<Long, Entry>> = coroutineScope {
        files.map { (header, written) ->
            async(Dispatchers.IO) {
                val head = if (header.isNote()) {
                    toResult { NodeFs.File.fromPath(rootPath, header.relativePath).readHead(HEAD_BYTES) }
                        .onFailure { Log.w(TAG, "could not read ${header.relativePath}") }
                        .getOrDefault("")
                } else {
                    null
                }

                header.relativePath to (header.lastModifiedTimeMillis to entryOf(header, written, head))
            }
        }.awaitAll().toMap()
    }

    fun absolutePath(entry: Entry): String = "${repo.path}/${entry.relativePath}"
}

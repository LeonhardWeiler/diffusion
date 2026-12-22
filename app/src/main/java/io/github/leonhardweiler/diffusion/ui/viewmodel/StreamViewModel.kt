package io.github.leonhardweiler.diffusion.ui.viewmodel

import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.IndexState
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.entryOf
import io.github.leonhardweiler.diffusion.data.index.rowsOf
import io.github.leonhardweiler.diffusion.data.index.splitTag
import io.github.leonhardweiler.diffusion.data.index.streamOf
import io.github.leonhardweiler.diffusion.data.index.tagOf
import io.github.leonhardweiler.diffusion.data.index.tagged
import io.github.leonhardweiler.diffusion.data.index.tagsOf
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

/** [back] leads from the new paths to the old ones. */
class Retagged(val tag: String?, val back: Map<String, String>)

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

    /** Out of the field, but not in a file yet. */
    private val sending = mutableStateListOf<String>()

    private fun unsent() = (sending + draft.text.toString())
        .filter { it.isNotBlank() }
        .joinToString("\n\n")

    private var isDraftLoaded = false

    init {
        viewModelScope.launch {
            putBack(storageManager.draft())
            isDraftLoaded = true

            snapshotFlow { draft.text }.collectLatest {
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

        draft.setTextAndPlaceCursorAtEnd(
            listOf(text, draft.text.toString()).filter { it.isNotBlank() }.joinToString("\n\n")
        )
    }

    /** The draft on the disk holds the text until its file is written. */
    fun send(onSent: (relativePath: String) -> Unit = {}) {
        val text = draft.text.toString().trim()
        if (text.isEmpty() || !isDraftLoaded) return
        val at = LocalDateTime.now()
        val (message, tag) = splitTag(text, tags.value)

        _undo.value = null

        sending += text
        draft.clearText()

        storageManager.startWrite {
            storageManager.saveDraft(::unsent)
            val sent = storageManager.createMessage(message, at, tag)

            withContext(Dispatchers.Main) {
                if (sent.isFailure) putBack(text)
                sending -= text
                saveDraft()
                sent.onSuccess(onSent)
            }
        }
    }

    /** The last change of tags, until the next change. */
    private val _undo = mutableStateOf<Retagged?>(null)
    val undo: State<Retagged?> get() = _undo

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
            made.entries.firstOrNull()?.let { (_, to) ->
                _undo.value = Retagged(tagOf(to), made.entries.associate { (from, to) -> to to from })
            }
        }
        return made
    }

    fun undoRetag() {
        val back = _undo.value?.back ?: return
        _undo.value = null

        storageManager.startWrite {
            withContext(Dispatchers.IO) { storageManager.moveNotes(back) }
        }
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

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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Filter
import io.github.leonhardweiler.diffusion.data.index.IndexState
import io.github.leonhardweiler.diffusion.data.index.LIMIT_FILE_SIZE
import io.github.leonhardweiler.diffusion.data.index.Links
import io.github.leonhardweiler.diffusion.data.index.Sign
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.entryOf
import io.github.leonhardweiler.diffusion.data.index.filtersFor
import io.github.leonhardweiler.diffusion.data.index.joined
import io.github.leonhardweiler.diffusion.data.index.openTasksOf
import io.github.leonhardweiler.diffusion.data.index.passing
import io.github.leonhardweiler.diffusion.data.index.replyOf
import io.github.leonhardweiler.diffusion.data.index.rowsOf
import io.github.leonhardweiler.diffusion.data.index.search
import io.github.leonhardweiler.diffusion.data.index.signIn
import io.github.leonhardweiler.diffusion.data.index.splitHead
import io.github.leonhardweiler.diffusion.data.index.splitTag
import io.github.leonhardweiler.diffusion.data.index.streamOf
import io.github.leonhardweiler.diffusion.data.index.tagOf
import io.github.leonhardweiler.diffusion.data.index.tagged
import io.github.leonhardweiler.diffusion.data.index.tagsOf
import io.github.leonhardweiler.diffusion.data.index.taskOf
import io.github.leonhardweiler.diffusion.data.index.withReply
import io.github.leonhardweiler.diffusion.data.index.withTask
import io.github.leonhardweiler.diffusion.data.index.withoutSign
import io.github.leonhardweiler.diffusion.data.index.wordsIn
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Serializable
import java.time.LocalDate
import java.time.LocalDateTime

private const val TAG = "StreamViewModel"

private const val HEAD_BYTES = 2_000

private const val DRAFT_DEBOUNCE_MS = 500L

class Change(@StringRes val text: Int, val tag: String? = null, val revert: suspend () -> Unit)

/** [offered] are the filters that [sign] can become. */
class Results(val rows: List<StreamRow>, val isDone: Boolean, val sign: Sign?, val offered: List<Filter>)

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

    /** The file name of the entry that the draft belongs to. */
    val replyTo: MutableState<String?> = mutableStateOf(null)

    /** Out of the field, but not in a file yet. */
    private val sending = mutableStateListOf<String>()

    private fun typed() =
        withReply(withTask(draft.text.toString(), if (isTask.value) Task() else null), replyTo.value)

    private fun unsent() = joined(sending + typed())

    private var isDraftLoaded = false

    init {
        viewModelScope.launch {
            putBack(storageManager.draft())
            isDraftLoaded = true

            snapshotFlow { Triple(draft.text, isTask.value, replyTo.value) }.collectLatest { (text) ->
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
        replyTo.value = replyOf(all)
    }

    /**
     * The draft on the disk holds the text until its file is written.
     * Without a reply of its own the message belongs to [linkedTo].
     */
    fun send(asTask: Boolean, linkedTo: String?, onSent: (relativePath: String) -> Unit = {}) {
        val text = draft.text.toString().trim()
        if (text.isEmpty() || !isDraftLoaded) return
        val at = LocalDateTime.now()
        val (message, tag) = splitTag(text, tags.value)
        val due = dueIn(message, at)
        val task = if (asTask || isTask.value && due != null) Task(due = due) else null
        val target = replyTo.value ?: linkedTo
        val unsent = withReply(withTask(text, task), target)

        _undo.value = null

        sending += unsent
        draft.clearText()
        isTask.value = false
        replyTo.value = null

        storageManager.startWrite {
            storageManager.saveDraft(::unsent)
            val sent = storageManager.createMessage(withReply(withTask(message, task), target), at, tag)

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

    fun replyRemoved(relativePath: String, before: String) {
        _undo.value = Change(R.string.link_removed) {
            storageManager.changeNote(relativePath) { withReply(it, before) }
        }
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

    @OptIn(ExperimentalCoroutinesApi::class)
    private val entries: StateFlow<List<Entry>> = repo.noteIndex.state
        .flatMapLatest(::entriesOf)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val rows: StateFlow<List<StreamRow>> = entries
        .map { rowsOf(it.map(Links(it)::messageOf)) }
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

    val query = TextFieldState()

    private val _isSearching = mutableStateOf(false)
    val isSearching: State<Boolean> get() = _isSearching

    private val _filters = mutableStateOf(emptyList<Filter>())
    val filters: State<List<Filter>> get() = _filters

    fun openSearch() {
        _isSearching.value = true
    }

    /** The screen saves the search, because this model ends with the activity. */
    val searchSaver = listSaver<StreamViewModel, Serializable>(
        save = { listOf(isSearching.value, query.text.toString()) + filters.value },
        restore = { saved ->
            _isSearching.value = saved[0] as Boolean
            query.setTextAndPlaceCursorAtEnd(saved[1] as String)
            _filters.value = saved.filterIsInstance<Filter>()
            this
        },
    )

    fun closeSearch() {
        _isSearching.value = false
        _filters.value = emptyList()
        query.clearText()
    }

    /** Takes the place of the sign that is being typed. */
    fun addFilter(filter: Filter) {
        _filters.value += filter
        query.setTextAndPlaceCursorAtEnd(withoutSign(query.text))
    }

    fun removeFilter(filter: Filter) {
        _filters.value -= filter
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val holdingWords = snapshotFlow { wordsIn(query.text) }
        .distinctUntilChanged()
        .flatMapLatest { words ->
            val known = HashMap<String, String?>()

            entries.flatMapLatest { search(it, words, known, ::readWhole) }
        }

    val results: StateFlow<Results?> =
        combine(
            holdingWords,
            snapshotFlow { _filters.value to signIn(query.text)?.first },
            entries.map(::Links),
        ) { found, (filters, sign), links ->
            val today = LocalDate.now()

            Results(
                rows = rowsOf(found.entries.passing(filters, today).map(links::messageOf)),
                isDone = found.isDone,
                sign = sign,
                offered = sign?.let { filtersFor(it, found.entries, filters, today) }.orEmpty(),
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun readWhole(entry: Entry): String? = withContext(Dispatchers.IO) {
        val file = NodeFs.File.fromPath(repo.path, entry.relativePath)

        toResult { if (file.fileSize() > LIMIT_FILE_SIZE) null else splitHead(file.readText()).second.trim() }
            .onFailure { Log.w(TAG, "could not read ${entry.relativePath}") }
            .getOrNull()
    }

    private fun entriesOf(state: IndexState) = flow {
        val notes = state.notes.values
        val known = repo.noteIndex.entries
        val undated = repo.noteIndex.undated

        suspend fun show() = streamOf(
            dated = notes.mapNotNull { note ->
                (writtenIn(note.fileName) ?: undated[note.fileName])?.let { note to it }
            },
            known = known,
            read = { files -> readHeads(state.rootPath, files).also { known += it } },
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

                // a character that does not fit is missing at the end
                val isCut = head != null && head.encodeToByteArray().size > HEAD_BYTES - 4
                val entry = entryOf(header, written, head).copy(isCut = isCut)

                header.relativePath to (header.lastModifiedTimeMillis to entry)
            }
        }.awaitAll().toMap()
    }

    fun absolutePath(entry: Entry): String = "${repo.path}/${entry.relativePath}"
}

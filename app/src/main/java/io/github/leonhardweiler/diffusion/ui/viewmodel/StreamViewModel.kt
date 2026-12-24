package io.github.leonhardweiler.diffusion.ui.viewmodel

import kotlinx.coroutines.flow.MutableStateFlow
import io.github.leonhardweiler.diffusion.data.index.renderedIn
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.placeCursorAtEnd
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
import io.github.leonhardweiler.diffusion.data.index.LIMIT_FILE_SIZE
import io.github.leonhardweiler.diffusion.data.index.Links
import io.github.leonhardweiler.diffusion.data.index.Sign
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.filtersFor
import io.github.leonhardweiler.diffusion.data.index.fullText
import io.github.leonhardweiler.diffusion.data.index.joined
import io.github.leonhardweiler.diffusion.data.index.nearest
import io.github.leonhardweiler.diffusion.data.index.rowsWith
import io.github.leonhardweiler.diffusion.data.index.openTasksOf
import io.github.leonhardweiler.diffusion.data.index.passing
import io.github.leonhardweiler.diffusion.data.index.readable
import io.github.leonhardweiler.diffusion.data.index.replyOf
import io.github.leonhardweiler.diffusion.data.index.repointed
import io.github.leonhardweiler.diffusion.data.index.rowsOf
import io.github.leonhardweiler.diffusion.data.index.search
import io.github.leonhardweiler.diffusion.data.index.signIn
import io.github.leonhardweiler.diffusion.data.index.splitHead
import io.github.leonhardweiler.diffusion.data.index.splitTag
import io.github.leonhardweiler.diffusion.data.index.tagOf
import io.github.leonhardweiler.diffusion.data.index.taskFrom
import io.github.leonhardweiler.diffusion.data.index.tagged
import io.github.leonhardweiler.diffusion.data.index.tagsOf
import io.github.leonhardweiler.diffusion.data.index.titled
import io.github.leonhardweiler.diffusion.data.index.taskOf
import io.github.leonhardweiler.diffusion.data.index.withBox
import io.github.leonhardweiler.diffusion.data.index.withFiles
import io.github.leonhardweiler.diffusion.data.index.withRecognised
import io.github.leonhardweiler.diffusion.data.index.withReply
import io.github.leonhardweiler.diffusion.data.index.withTask
import io.github.leonhardweiler.diffusion.data.index.withoutSign
import io.github.leonhardweiler.diffusion.data.index.wordsIn
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.helper.Shared
import io.github.leonhardweiler.diffusion.helper.joinedDraft
import io.github.leonhardweiler.diffusion.manager.Player
import io.github.leonhardweiler.diffusion.manager.Recorder
import io.github.leonhardweiler.diffusion.manager.readEntries
import io.github.leonhardweiler.diffusion.utils.toResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.Serializable
import java.time.LocalDate
import java.time.LocalDateTime

private const val TAG = "StreamViewModel"

private const val DRAFT_DEBOUNCE_MS = 500L
private const val TICK_MS = 300L

/** [detail] is the tag or the number that [text] names. */
class Change(@StringRes val text: Int, val detail: Any? = null, val revert: suspend () -> Unit)

/**
 * [words] are to be marked. [isExact] is false if [rows] only come near to what was searched for.
 * [offered] are the filters that [sign] can become.
 */
class Results(
    val rows: List<StreamRow>,
    val words: List<String>,
    val isExact: Boolean,
    val isDone: Boolean,
    val sign: Sign?,
    val offered: List<Filter>,
)

/** What the stream shows, and what is sent from it becomes. */
enum class Shown { All, Tasks, LongNotes }

/** Everything, or only what has [tag]. The most urgent one of [openTasks] is the first. */
class Stream(
    val tag: String? = null,
    val rows: List<StreamRow> = emptyList(),
    val openTasks: List<StreamRow.Message> = emptyList(),
    val longNotes: List<StreamRow> = emptyList(),
)

class StreamViewModel : ViewModel() {
    private val repo = MyApp.appModule.activeRepo
    private val storageManager = repo.storageManager
    private val appScope = MyApp.appModule.appScope
    private val uiHelper = MyApp.appModule.uiHelper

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

    /** The files that go out with the draft. */
    val attachments = repo.attachments

    val recorder = Recorder(MyApp.appModule.context, appScope, attachments)

    val player = Player(MyApp.appModule.context, viewModelScope) {
        uiHelper.makeToast(uiHelper.getString(R.string.error_play))
    }

    /** Out of the field, but not in a file yet. */
    private val sending = mutableStateListOf<String>()

    private fun typed() =
        withReply(withTask(draft.text.toString(), if (isTask.value) Task() else null), replyTo.value)

    private fun unsent() = joined(sending + typed())

    private val _isDraftLoaded = mutableStateOf(false)
    val isDraftLoaded: State<Boolean> get() = _isDraftLoaded

    init {
        viewModelScope.launch {
            attachments.load()
            putBack(storageManager.draft())
            _isDraftLoaded.value = true

            snapshotFlow { Triple(draft.text, isTask.value, replyTo.value) }.collectLatest { (text) ->
                if (text.isBlank()) isTask.value = false
                delay(DRAFT_DEBOUNCE_MS)
                storageManager.saveDraft(::unsent)
            }
        }
    }

    fun saveDraft() {
        if (!isDraftLoaded.value) return

        appScope.launch { storageManager.saveDraft(::unsent) }
    }

    /** Next to what is in the draft already. */
    fun take(shared: Shared) {
        draft.setTextAndPlaceCursorAtEnd(joinedDraft(draft.text.toString(), shared.text))
        shared.uris.forEach(attachments::add)
        saveDraft()
    }

    /** What another activity returns can arrive before the draft is read, if the process ended meanwhile. */
    private suspend fun awaitDraft() = snapshotFlow { isDraftLoaded.value }.first { it }

    fun attach(uris: List<Uri>) {
        viewModelScope.launch {
            awaitDraft()
            uris.forEach(attachments::add)
        }
    }

    suspend fun newPhoto(): File {
        recorder.stop()
        return attachments.newTaken("Photo.jpg")
    }

    fun attachTaken() {
        appScope.launch { attachments.addTaken() }
    }

    fun startRecording() {
        viewModelScope.launch {
            awaitDraft()
            recorder.start().onFailure {
                uiHelper.makeToast(uiHelper.getString(R.string.error_record, it.message))
            }
        }
    }

    /** Nothing is recorded or played while nobody sees it. */
    fun silence() {
        recorder.startStop()
        player.pause()
    }

    override fun onCleared() {
        recorder.startStop()
        player.close()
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
     * Without a reply of its own the message belongs to [linkedTo], and without a tag of its own it gets [tag].
     */
    fun send(shown: Shown, tag: String?, linkedTo: String?, onSent: (relativePath: String) -> Unit = {}) {
        if (recorder.since.value != null) {
            viewModelScope.launch {
                recorder.stop()
                send(shown, tag, linkedTo, onSent)
            }
            return
        }

        val text = draft.text.toString().trim()
        val files = attachments.files.value
        if (text.isEmpty() && files.isEmpty() || files.any { it.name == null } || !isDraftLoaded.value) return
        player.close()
        val attached = attachments.take()
        val at = LocalDateTime.now()
        val (typed, typedTag) = splitTag(text, tags.value)
        val message = if (shown == Shown.LongNotes) titled(typed) else typed
        val due = dueIn(message, at)
        val task = if (shown == Shown.Tasks || isTask.value && due != null) Task(due = due) else null
        val target = replyTo.value ?: linkedTo
        val unsent = withReply(withTask(text, task), target)

        _undo.value = null

        sending += unsent
        draft.clearText()
        isTask.value = false
        replyTo.value = null

        storageManager.startWrite {
            storageManager.saveDraft(::unsent)
            val sent = storageManager.createMessage(withReply(withTask(message, task), target), at, typedTag ?: tag, attached)

            withContext(Dispatchers.Main) {
                if (sent.isFailure) {
                    putBack(unsent)
                    attachments.putBack(attached)
                }
                sending -= unsent
                saveDraft()
                sent.onSuccess(onSent)
            }
        }
    }

    private val _undo = mutableStateOf<Change?>(null)

    /** The last change, for a moment or until the next one. */
    val undo: State<Change?> get() = _undo

    fun forgetUndo(change: Change) {
        if (_undo.value === change) _undo.value = null
    }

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

    fun startTick(relativePath: String, box: Int, isTicked: Boolean) {
        storageManager.startWrite {
            withContext(Dispatchers.IO) { storageManager.changeNote(relativePath) { withBox(it, box, isTicked) } }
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

    fun fileDetached(relativePath: String, before: List<String>) {
        _undo.value = Change(R.string.file_detached) {
            storageManager.changeNote(relativePath) { withFiles(it, before) }
        }
    }

    /** All of them become tasks, or none is one any longer if all were. */
    fun startToggleTasks(entries: List<Entry>) {
        val now = LocalDateTime.now()
        val areTasks = entries.all { it.task != null }
        val changes = if (areTasks) entries.associateWith { null }
        else entries.filter { it.task == null }.associateWith { taskFrom(it, now) }

        storageManager.startWrite {
            val made = withContext(Dispatchers.IO) {
                changes.filter { (entry, task) ->
                    storageManager.changeNote(entry.relativePath) { withTask(it, task) }.isSuccess
                }
            }
            if (made.isNotEmpty()) offerUndo(Change(if (areTasks) R.string.no_longer_a_task else R.string.now_a_task) {
                made.keys.forEach { entry ->
                    storageManager.changeNote(entry.relativePath) { withTask(it, entry.task) }
                }
            })
        }
    }

    private suspend fun offerUndo(change: Change) = withContext(Dispatchers.Main) { _undo.value = change }

    /** The files that the entries at [relativePaths] hold. */
    private fun heldBy(relativePaths: List<String>): List<String> {
        val paths = relativePaths.toSet()

        return entries.value.filter { it.relativePath in paths }.flatMap { it.files }.map { it.relativePath }
    }

    fun startDelete(relativePaths: List<String>) {
        player.close()
        _undo.value = null
        val held = heldBy(relativePaths)

        storageManager.startWrite {
            val binned = withContext(Dispatchers.IO) { storageManager.binNotes(relativePaths + held) }

            if (binned.isNotEmpty()) offerUndo(Change(R.string.deleted_count, binned.count { it.header.relativePath !in held }) {
                storageManager.putBack(binned)
            })
        }
    }

    /** Into the first of [parts], the oldest one. */
    fun startMerge(parts: List<Entry>, onMerged: (fileName: String) -> Unit) {
        _undo.value = null

        storageManager.startWrite {
            val merge = withContext(Dispatchers.IO) {
                // what the stream has read so far may not hold all links
                val entries = repo.readEntries(repo.noteIndex.state.value).last()
                storageManager.mergeNotes(parts, entries)
            }.getOrElse { return@startWrite }

            withContext(Dispatchers.Main) {
                val name = parts.first().fileName
                val newNames = parts.associate { it.fileName to name }
                val replyBefore = replyTo.value
                val replyAfter = replyBefore?.let { newNames[it] ?: it }
                val textBefore = draft.text.toString()
                val textAfter = repointed(textBefore, newNames)

                fun changeDraft(reply: String?, text: String) {
                    replyTo.value = reply
                    if (text != draft.text.toString()) draft.setTextAndPlaceCursorAtEnd(text)
                }

                changeDraft(replyAfter, textAfter)
                _undo.value = Change(R.string.merged_count, parts.size) {
                    storageManager.undoMerge(merge)
                    withContext(Dispatchers.Main) {
                        if (replyTo.value == replyAfter && draft.text.toString() == textAfter)
                            changeDraft(replyBefore, textBefore)
                    }
                }
                onMerged(name)
            }
        }
    }

    /** What [entries] say, for another app. */
    suspend fun textOf(entries: List<Entry>): String = withContext(Dispatchers.IO) {
        entries.mapNotNull { storageManager.openNote(it.relativePath)?.content?.let { file -> fullText(it, file) } }
            .joinToString("\n\n") { readable(it).first }
    }

    // Both return the old paths with the new ones, for [retag].
    fun retagging(relativePaths: List<String>, tag: String?) =
        (relativePaths + heldBy(relativePaths)).associateWith { tagged(it, tag) }

    fun renaming(tag: String, newTag: String?) = repo.noteIndex.state.value.notes.keys
        .filter { tagOf(it) == tag }
        .associateWith { tagged(it, newTag) }

    fun setTagHue(tag: String, hue: Int) {
        appScope.launch { repo.prefs.changeTagHues { it + (tag to hue) } }
    }

    /** What belongs to [tag] on this device goes over to [newTag], unless that has its own. */
    fun follow(tag: String, newTag: String) {
        if (chosenTag.value == tag) chosenTag.value = newTag
        appScope.launch { repo.prefs.changeTagHues { hues -> hues + (newTag to (hues[newTag] ?: hues.getValue(tag))) } }
    }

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

    val entries: StateFlow<List<Entry>> = repo.entries

    val rows: StateFlow<List<StreamRow>> = entries
        .map { rowsOf(it.map(Links(it)::messageOf)) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var shownTasks = 0

    @OptIn(ExperimentalCoroutinesApi::class)
    private val openTasks = rows
        .map(::openTasksOf)
        .flowOn(Dispatchers.Default)
        .transformLatest { tasks ->
            // the tick is seen before its task goes
            if (tasks.size < shownTasks) delay(TICK_MS)
            shownTasks = tasks.size
            emit(tasks)
        }

    val chosenTag = MutableStateFlow<String?>(null)

    val stream: StateFlow<Stream> = combine(rows, openTasks, chosenTag) { rows, tasks, chosen ->
        val tag = chosen?.takeIf { it in tagsOf(rows) }
        val ofTag = if (tag == null) rows else rowsWith(rows) { it.tag == tag }

        Stream(
            tag = tag,
            rows = ofTag,
            openTasks = if (tag == null) tasks else tasks.filter { it.entry.tag == tag },
            longNotes = rowsWith(ofTag) { it.isLong },
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Stream())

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

    /** The screen saves the search and the tag, because this model ends with the activity. */
    val saver = listSaver<StreamViewModel, Serializable>(
        save = { listOf(isSearching.value, query.text.toString(), chosenTag.value.orEmpty()) + filters.value },
        restore = { saved ->
            _isSearching.value = saved[0] as Boolean
            query.setTextAndPlaceCursorAtEnd(saved[1] as String)
            chosenTag.value = (saved[2] as String).ifEmpty { null }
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
    fun addFilter(filter: Filter) = query.edit { addFilter(filter, this) }

    fun addFilter(filter: Filter, query: TextFieldBuffer) {
        _filters.value += filter
        query.replace(0, query.length, withoutSign(query.asCharSequence()))
        query.placeCursorAtEnd()
    }

    fun removeFilter(filter: Filter) {
        _filters.value -= filter
    }

    private val searched = combine(entries, repo.recognised, ::withRecognised)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val holdingWords = snapshotFlow { wordsIn(query.text) }
        .distinctUntilChanged()
        .flatMapLatest { words ->
            val known = HashMap<String, String?>()

            searched.flatMapLatest { search(it, words, known, ::readWhole).map { found -> words to found } }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<Results?> =
        combine(
            holdingWords,
            snapshotFlow { _filters.value to signIn(query.text)?.first },
            searched.map { it to Links(it) },
            ::Triple,
        ).transformLatest { (holding, narrowing, all) ->
            val (words, found) = holding
            val (filters, sign) = narrowing
            val (entries, links) = all
            val today = LocalDate.now()

            suspend fun show(found: List<Entry>, words: List<String>, isExact: Boolean, isDone: Boolean) = emit(
                Results(
                    rows = rowsOf(found.passing(filters, today).map(links::messageOf)),
                    words = words,
                    isExact = isExact,
                    isDone = isDone,
                    sign = sign,
                    offered = sign?.let { filtersFor(it, found, filters, today) }.orEmpty(),
                )
            )

            val isMissing = found.isDone && words.isNotEmpty() && found.entries.passing(filters, today).isEmpty()
            show(found.entries, words, isExact = true, isDone = found.isDone && !isMissing)
            if (!isMissing) return@transformLatest

            val near = nearest(entries.passing(filters, today), words, ::readWhole)
            if (near.entries.isEmpty()) show(found.entries, words, isExact = true, isDone = true)
            else show(near.entries, near.words, isExact = false, isDone = true)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun readWhole(entry: Entry): String? = withContext(Dispatchers.IO) {
        val file = NodeFs.File.fromPath(repo.path, entry.relativePath)

        toResult {
            if (file.fileSize() > LIMIT_FILE_SIZE) null
            else renderedIn(entry.fileName, splitHead(file.readText()).second.trim(), dense = entry.title != null).text
        }
            .onFailure { Log.w(TAG, "could not read ${entry.relativePath}") }
            .getOrNull()
    }

    fun absolutePath(entry: Entry): String = "${repo.path}/${entry.relativePath}"
}

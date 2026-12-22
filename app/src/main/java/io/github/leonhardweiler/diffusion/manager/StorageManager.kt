package io.github.leonhardweiler.diffusion.manager

import android.util.Log
import androidx.annotation.StringRes
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.LIMIT_FILE_SIZE
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.index.NoteFolder
import io.github.leonhardweiler.diffusion.data.index.NoteIndex
import io.github.leonhardweiler.diffusion.data.index.freeName
import io.github.leonhardweiler.diffusion.data.index.generateUid
import io.github.leonhardweiler.diffusion.data.index.merged
import io.github.leonhardweiler.diffusion.data.index.nameAt
import io.github.leonhardweiler.diffusion.data.index.repointed
import io.github.leonhardweiler.diffusion.data.index.tagged
import io.github.leonhardweiler.diffusion.data.index.withFiles
import io.github.leonhardweiler.diffusion.helper.getParentPath
import io.github.leonhardweiler.diffusion.manager.git.mergeTexts
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import io.github.leonhardweiler.diffusion.utils.toResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import kotlin.Result.Companion.failure
import kotlin.Result.Companion.success

private const val TAG = "StorageManager"

private const val GIT_KEEP = ".gitkeep"

private const val WRITE_TEMP = ".git/diffusion-write"

private const val BIN = ".git/diffusion-bin"

private const val DRAFT = ".git/diffusion-draft"

private const val DRAFT_TEMP = ".git/diffusion-draft-write"

/** A file that was removed and can still be put back from [place]. */
class Binned(val header: NoteHeader, val place: String)

/** [texts] are what the changed files held before and hold now, [moves] the new tag of the entry that stays. */
class Merge(
    val relativePath: String,
    val texts: Map<String, Pair<String, String>>,
    val binned: List<Binned>,
    val moves: Map<String, String>,
)

class StorageManager(private val repo: RepoSession, private val env: RepoEnvironment) {
    private val uiHelper = env.uiHelper

    private val index: NoteIndex get() = repo.noteIndex

    private val gitManager: GitManager get() = repo.gitManager

    private val repoPath: String get() = repo.path

    private val locker = Mutex()

    private val syncing = Mutex()

    private val drafting = Mutex()

    private val sync = RepoSync(
        repo = repo,
        env = env,
        files = locker,
        refreshLocalChanges = ::refreshChangeState,
        rebuildIndex = { readIndex() },
    )

    val syncState: StateFlow<SyncState> = sync.state

    private val _hasLocalChanges: MutableStateFlow<Boolean> = MutableStateFlow(false)

    val hasLocalChanges: StateFlow<Boolean> = _hasLocalChanges

    private suspend fun refreshLocalChanges() {
        _hasLocalChanges.value = gitManager.hasLocalChanges().getOrDefault(false)
    }

    /** Walks the whole working tree, too slow after every typing pause. */
    suspend fun refreshChangeState(): Unit = locker.withLock {
        refreshLocalChanges()
    }

    fun announceSyncStart() = sync.announceStart()

    suspend fun syncWithRemote(announceErrors: Boolean = true): Result<Unit> = syncing.withLock {
        // the last thing typed belongs into this sync
        lastWrite?.join()

        sync.run(announceErrors)
    }

    /** Every note write goes through here, so a sync can wait for it. */
    fun startWrite(f: suspend () -> Unit): Job =
        env.appScope.launch { f() }.also { lastWrite = it }

    @Volatile
    private var lastWrite: Job? = null

    suspend fun rebuildIndex(
        progressCb: ((Progress) -> Unit)? = null
    ): Unit = locker.withLock {
        refreshLocalChanges()
        readIndex(progressCb)
    }

    private suspend fun readIndex(progressCb: ((Progress) -> Unit)? = null) {
        if (repo.exists) index.rebuild(repoPath, progressCb)
    }

    /** Read behind the last write, or null after saying why it cannot be opened. */
    suspend fun openNote(relativePath: String): Note? = withContext(Dispatchers.IO) {
        lastWrite?.join()
        index.state.first { it.reads > 0 }
        load(relativePath)
    }

    private fun load(relativePath: String): Note? {
        val file = NodeFs.File.fromPath(repoPath, relativePath)

        if (file.exist() && file.fileSize() > LIMIT_FILE_SIZE) {
            complain(R.string.error_note_too_large, file.fullName)
            return null
        }

        return index.loadNote(relativePath) ?: null.also { complain(R.string.error_note_not_found) }
    }

    /** For a note that nobody types in. An open one belongs to its editor. */
    suspend fun changeNote(relativePath: String, change: (String) -> String): Result<Unit> = locker.withLock {
        rewrite(relativePath, change).map { }
    }

    /** Returns what the file held before and holds now. */
    private suspend fun rewrite(relativePath: String, change: (String) -> String): Result<Pair<String, String>> {
        val note = toResult { load(relativePath) }.orComplain(R.string.error_note_not_found)
            .getOrElse { return failure(it) }
            ?: return failure(Exception("not loaded"))
        val content = change(note.content)

        return update {
            writeNote(note.copy(content = content, lastModifiedTimeMillis = Instant.now().toEpochMilli()))
                .map { note.content to content }
        }
    }

    /** Saves [note], typed on top of [base], next to what a sync wrote since, and returns what the file holds. */
    suspend fun updateNote(note: Note, base: String): Result<Note> = locker.withLock {
        Log.d(TAG, "updateNote: ${note.relativePath}")

        val file = note.toFileFs(repoPath)
        val onDisk = toResult { if (file.exist()) file.readText() else base }
            .orComplain(R.string.error_write_file)
            .getOrElse { return@withLock failure(it) }

        val merged = mergeTexts(base = base, ours = note.content, theirs = onDisk)
        if (note.content == base) return@withLock success(
            if (merged == base) note
            else note.copy(content = merged, lastModifiedTimeMillis = file.lastModifiedTime().toMillis())
        )

        val stored = if (merged == note.content) note else {
            note.copy(content = merged, lastModifiedTimeMillis = Instant.now().toEpochMilli())
        }

        update { writeNote(stored).map { stored } }
    }

    suspend fun createNote(note: Note): Result<Unit> = locker.withLock {
        Log.d(TAG, "createNote: $note")

        update {
            note.toFileFs(repoPath).create().orComplain(R.string.error_create_file)
                .onFailure { return@update failure(it) }

            writeNote(note)
        }
    }

    private val draftFile get() = NodeFs.File.fromPath(repoPath, DRAFT)

    /** The message that was typed but not sent. */
    suspend fun draft(): String = withContext(Dispatchers.IO) {
        drafting.withLock {
            toResult { if (draftFile.exist()) draftFile.readText() else "" }
                .onFailure { Log.e(TAG, "could not read the draft", it) }
                .getOrDefault("")
        }
    }

    /** [text] is asked for once it is its turn, so an older draft never replaces a newer one. */
    suspend fun saveDraft(text: () -> String): Unit = withContext(Dispatchers.IO) {
        drafting.withLock {
            draftFile.write(text(), temp = NodeFs.File.fromPath(repoPath, DRAFT_TEMP))
                .orComplain(R.string.error_write_file)
        }
    }

    /**
     * With [attached], names of [Attachments]. They are moved out first, so the text never names one that is not there.
     * Without a text each of them is an entry of its own. Returns the path of the message.
     */
    suspend fun createMessage(
        text: String,
        at: LocalDateTime,
        tag: String?,
        attached: List<String> = emptyList(),
    ): Result<String> = locker.withLock {
        fun free(name: String) =
            tagged(freeName(name) { NodeFs.File.fromPath(repoPath, tagged(it, tag)).exist() }, tag)

        update {
            val moves = mutableMapOf<String, String>()

            fun undo(cause: Throwable): Result<String> {
                moves.forEach { (from, to) -> moveFile(to, from) }
                return failure(cause)
            }

            attached.forEach { name ->
                val from = "$ATTACHED/$name"
                val to = free(nameAt(at, name))
                if (!moveFile(from, to)) return@update undo(Exception("could not move an attachment"))
                moves[from] = to
            }

            val path = if (text.isEmpty() && moves.isNotEmpty()) moves.values.last() else {
                val path = free(nameAt(at))
                val names = moves.values.map { it.substringAfterLast("/") }

                createFolderOf(path).onFailure { return@update undo(it) }
                writeNote(Note.new(relativePath = path, content = withFiles(text, names)))
                    .onFailure { return@update undo(it) }
                path
            }

            index.putHeaders(moves.values.map(::headerOf))
            success(path)
        }
    }

    private fun headerOf(relativePath: String): NoteHeader {
        val file = NodeFs.File.fromPath(repoPath, relativePath)

        return NoteHeader(relativePath, file.lastModifiedTime().toMillis(), generateUid(), file.fullName)
    }

    /** From the old path to the new one. Returns the moves that were made. */
    suspend fun moveNotes(moves: Map<String, String>): Map<String, String> = locker.withLock { move(moves) }

    private suspend fun move(moves: Map<String, String>): Map<String, String> {
        val made = moves.filter { (from, to) -> moveFile(from, to) }

        index.moveNotes(made)
        if (made.isNotEmpty()) refreshLocalChanges()
        return made
    }

    private fun moveFile(from: String, to: String): Boolean {
        val target = NodeFs.File.fromPath(repoPath, to)

        return if (target.exist()) complain(R.string.error_file_already_exist, to).isSuccess
        else createFolderOf(to).isSuccess &&
                NodeFs.File.fromPath(repoPath, from).moveTo(target.path)
                    .orComplain(R.string.error_write_file).isSuccess
    }

    /** They can be put back until the next ones are removed. */
    suspend fun binNotes(relativePaths: List<String>): List<Binned> = locker.withLock { bin(relativePaths) }

    private suspend fun bin(relativePaths: List<String>): List<Binned> {
        NodeFs.Folder.fromPath(repoPath, BIN).delete()
            .onFailure { Log.w(TAG, "could not empty the bin", it) }

        val batch = Instant.now().toEpochMilli()
        val binned = relativePaths.mapIndexedNotNull { i, relativePath ->
            val place = "$BIN/$batch-$i"

            index.state.value.notes[relativePath]?.let { Binned(it, place) }?.takeIf {
                NodeFs.File.fromPath(repoPath, relativePath).moveTo(NodeFs.File.fromPath(repoPath, place).path)
                    .orComplain(R.string.error_delete_file, relativePath).isSuccess
            }
        }

        index.removeNotesAt(binned.map { it.header.relativePath })
        if (binned.isNotEmpty()) refreshLocalChanges()
        return binned
    }

    suspend fun putBack(binned: List<Binned>): Unit = locker.withLock {
        val back = binned.filter { moveFile(it.place, it.header.relativePath) }

        index.putHeaders(back.map { it.header })
        if (back.isNotEmpty()) refreshLocalChanges()
    }

    /**
     * Into the first of [parts]. [entries] are all there are, as those that link to one of the others get rewritten.
     * Nothing is removed before all of that is written, so a text can be there twice, but not be missing.
     */
    suspend fun mergeNotes(parts: List<Entry>, entries: List<Entry>): Result<Merge> = locker.withLock {
        val target = parts.first()
        val files = parts.map { part ->
            part to (toResult { load(part.relativePath)?.content }.orComplain(R.string.error_note_not_found)
                .getOrElse { return@withLock failure(it) }
                ?: return@withLock failure(Exception("not loaded")))
        }

        val named = entries.associateBy { it.fileName }
        val text = merged(files, named::get)
        if (text.toByteArray().size > LIMIT_FILE_SIZE) {
            complain(R.string.error_too_large_together)
            return@withLock failure(Exception("too large"))
        }

        val gone = parts.drop(1)
        val newNames = gone.associate { it.fileName to target.fileName }
        val linking = (entries - parts.toSet()).filter { it.replyTo in newNames || it.linksTo.any(newNames::contains) }

        val texts = (listOf(target) + linking).associate { entry ->
            entry.relativePath to rewrite(entry.relativePath) { if (entry == target) text else repointed(it, newNames) }
                .getOrElse { return@withLock failure(it) }
        }
        val binned = bin(gone.map { it.relativePath })

        val path = tagged(target.relativePath, parts.firstNotNullOfOrNull { it.tag })
        val moves = if (path == target.relativePath) emptyMap() else move(mapOf(target.relativePath to path))

        success(Merge(moves[target.relativePath] ?: target.relativePath, texts, binned, moves))
    }

    /** A file that was typed in since keeps its text. */
    suspend fun undoMerge(merge: Merge) {
        putBack(merge.binned)
        moveNotes(merge.moves.entries.associate { (from, to) -> to to from })
        merge.texts.forEach { (path, texts) ->
            val (before, after) = texts
            changeNote(path) { if (it == after) before else it }
        }
    }

    private fun createFolderOf(relativePath: String): Result<Unit> {
        val path = getParentPath(relativePath)
        if (path in index.state.value.folders) return success(Unit)

        val folder = NoteFolder.new(relativePath = path)
        return folder.toFolderFs(repoPath).create()
            .orComplain(R.string.error_create_folder)
            .onSuccess { index.putFolder(folder) }
    }

    private fun writeNote(note: Note): Result<Unit> {
        val file = note.toFileFs(repoPath)

        return file.write(note.content, temp = NodeFs.File.fromPath(repoPath, WRITE_TEMP))
            .orComplain(R.string.error_write_file)
            .onSuccess {
                file.dateBy(note)
                index.putNote(note)
            }
    }

    suspend fun deleteNote(relativePath: String): Result<Unit> = deleteNotes(listOf(relativePath))

    suspend fun deleteNotes(relativePaths: List<String>): Result<Unit> = locker.withLock {
        Log.d(TAG, "deleteNotes: ${relativePaths.size}")

        update {
            val deleted = relativePaths.filter { relativePath ->
                val file = NodeFs.File.fromPath(repoPath, relativePath)
                file.delete().orComplain(R.string.error_delete_file, file.path).isSuccess
            }

            index.removeNotesAt(deleted)
            success(Unit)
        }
    }

    suspend fun renameNote(note: Note, newRelativePath: String): Result<Unit> = locker.withLock {
        Log.d(TAG, "renameNote: ${note.relativePath} -> $newRelativePath")

        if (note.relativePath == newRelativePath) return@withLock success(Unit)

        val target = NodeFs.File.fromPath(repoPath, newRelativePath)
        if (target.exist()) {
            return@withLock complain(R.string.error_file_already_exist, newRelativePath)
        }

        missingParent(newRelativePath)?.let {
            return@withLock complain(R.string.error_folder_not_found, it)
        }

        update {
            NodeFs.File.fromPath(repoPath, note.relativePath).moveTo(target.path)
                .onFailure { return@update failure(it) }

            index.moveNote(
                oldRelativePath = note.relativePath,
                note = Note(
                    relativePath = newRelativePath,
                    content = note.content,
                    lastModifiedTimeMillis = note.lastModifiedTimeMillis,
                    id = note.id,
                )
            )

            success(Unit)
        }
    }

    suspend fun createNoteFolder(noteFolder: NoteFolder): Result<Unit> = locker.withLock {
        Log.d(TAG, "createNoteFolder: $noteFolder")

        update {
            val folder = noteFolder.toFolderFs(repoPath)
            folder.create().orComplain(R.string.error_create_folder)
                .onFailure { return@update failure(it) }

            // git has no empty folders
            folder.createFile(GIT_KEEP).onFailure {
                Log.e(TAG, "could not create $GIT_KEEP in ${folder.path}: ${it.message}")
            }

            index.putFolder(noteFolder)

            success(Unit)
        }
    }

    suspend fun renameNoteFolder(
        noteFolder: NoteFolder,
        newRelativePath: String
    ): Result<Unit> = locker.withLock {
        Log.d(TAG, "renameNoteFolder: ${noteFolder.relativePath} -> $newRelativePath")

        val oldPath = noteFolder.relativePath
        if (oldPath == newRelativePath) return@withLock success(Unit)

        if (newRelativePath.startsWith("$oldPath/")) {
            return@withLock complain(R.string.error_folder_into_itself)
        }

        val target = NodeFs.Folder.fromPath(repoPath, newRelativePath)
        if (target.exist()) {
            return@withLock complain(R.string.error_folder_already_exist, newRelativePath)
        }

        missingParent(newRelativePath)?.let {
            return@withLock complain(R.string.error_folder_not_found, it)
        }

        update {
            NodeFs.Folder.fromPath(repoPath, oldPath).moveTo(target.path)
                .onFailure { return@update failure(it) }

            index.moveFolder(noteFolder, newRelativePath)

            success(Unit)
        }
    }

    private fun missingParent(relativePath: String): String? =
        getParentPath(relativePath).takeIf {
            it.isNotEmpty() && !NodeFs.Folder.fromPath(repoPath, it).exist()
        }

    private fun complain(@StringRes text: Int, vararg args: Any?): Result<Unit> {
        val message = uiHelper.getString(text, *args)
        Log.e(TAG, message)
        uiHelper.makeToast(message)
        return failure(Exception(message))
    }

    suspend fun deleteNoteFolder(noteFolder: NoteFolder): Result<Unit> =
        deleteNoteFolders(listOf(noteFolder))

    suspend fun deleteNoteFolders(noteFolders: List<NoteFolder>): Result<Unit> = locker.withLock {
        Log.d(TAG, "deleteNoteFolders: ${noteFolders.size}")

        update {
            val deleted = noteFolders.filter { noteFolder ->
                val folder = noteFolder.toFolderFs(repoPath)
                folder.delete().orComplain(R.string.error_delete_folder).isSuccess
            }

            index.removeFolders(deleted)

            success(Unit)
        }
    }

    private fun NodeFs.File.dateBy(note: Note) =
        setLastModifiedTime(note.lastModifiedTimeMillis).onFailure {
            Log.w(TAG, "could not date $path: ${it.message}")
        }

    private fun <T> Result<T>.orComplain(@StringRes text: Int, vararg args: Any?): Result<T> =
        onFailure { cause ->
            val message = uiHelper.getString(text, *args, cause.message)
            Log.e(TAG, message)
            uiHelper.makeToast(message)
        }

    private suspend fun <T> update(
        f: suspend () -> Result<T>
    ): Result<T> {
        return f().onSuccess {
            _hasLocalChanges.value = true
        }.onFailure { err ->
            err.message?.let { Log.e(TAG, it) }
        }
    }
}

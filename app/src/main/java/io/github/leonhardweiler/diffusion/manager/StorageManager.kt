package io.github.leonhardweiler.diffusion.manager

import android.util.Log
import androidx.annotation.StringRes
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.data.index.LIMIT_FILE_SIZE
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.index.NoteFolder
import io.github.leonhardweiler.diffusion.data.index.NoteIndex
import io.github.leonhardweiler.diffusion.data.index.messageName
import io.github.leonhardweiler.diffusion.data.index.tagged
import io.github.leonhardweiler.diffusion.helper.getParentPath
import io.github.leonhardweiler.diffusion.manager.git.mergeTexts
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

private const val DRAFT = ".git/diffusion-draft"

private const val DRAFT_TEMP = ".git/diffusion-draft-write"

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
        val note = toResult { load(relativePath) }.orComplain(R.string.error_note_not_found)
            .getOrElse { return@withLock failure(it) }
            ?: return@withLock failure(Exception("not loaded"))

        update {
            writeNote(
                note.copy(content = change(note.content), lastModifiedTimeMillis = Instant.now().toEpochMilli())
            )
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

    /** Returns the path of the new file. */
    suspend fun createMessage(text: String, at: LocalDateTime, tag: String?): Result<String> = locker.withLock {
        val name = messageName(at) { NodeFs.File.fromPath(repoPath, tagged(it, tag)).exist() }
        val path = tagged(name, tag)

        update {
            createFolderOf(path).onFailure { return@update failure(it) }
            writeNote(Note.new(relativePath = path, content = text)).map { path }
        }
    }

    /** From the old path to the new one. Returns the moves that were made. */
    suspend fun moveNotes(moves: Map<String, String>): Map<String, String> = locker.withLock {
        val made = moves.filter { (from, to) ->
            val target = NodeFs.File.fromPath(repoPath, to)

            if (target.exist()) complain(R.string.error_file_already_exist, to).isSuccess
            else createFolderOf(to).isSuccess &&
                    NodeFs.File.fromPath(repoPath, from).moveTo(target.path)
                        .orComplain(R.string.error_write_file).isSuccess
        }

        index.moveNotes(made)
        if (made.isNotEmpty()) refreshLocalChanges()
        made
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

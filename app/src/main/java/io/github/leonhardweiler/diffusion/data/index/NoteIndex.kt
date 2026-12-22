package io.github.leonhardweiler.diffusion.data.index

import android.os.SystemClock
import android.util.Log
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.helper.movedUnder
import io.github.leonhardweiler.diffusion.manager.Progress
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "NoteIndex"

const val LIMIT_FILE_SIZE = 2 * 1024 * 1024

/** [reads] counts the reads of the whole repository. */
data class IndexState(
    val rootPath: String = "",
    val notes: Map<String, NoteHeader> = emptyMap(),
    val folders: Map<String, NoteFolder> = emptyMap(),
    val reads: Int = 0,
)

class NoteIndex {
    private val _state = MutableStateFlow(IndexState())
    val state: StateFlow<IndexState> = _state

    /** What the stream has read, with the time the file was changed. */
    val entries: MutableMap<String, Pair<Long, Entry>> = ConcurrentHashMap()

    /** By file name: a new tag changes the folder, not the date. */
    val undated: MutableMap<String, Written> = ConcurrentHashMap()

    suspend fun rebuild(rootPath: String, progressCb: ((Progress) -> Unit)? = null) {
        val startedAt = SystemClock.elapsedRealtime()

        val notes = HashMap<String, NoteHeader>()
        val folders = HashMap<String, NoteFolder>()

        val rootFs = NodeFs.Folder.fromPath(rootPath)
        folders[""] = NoteFolder.new(relativePath = "")

        val rootLength = rootFs.path.length + 1

        suspend fun readFolder(folder: NodeFs.Folder) {
            folder.forEachNodeFs { nodeFs ->

                if (nodeFs.isHidden() || nodeFs.isSym()) return@forEachNodeFs

                val relativePath = nodeFs.path.substring(startIndex = rootLength)

                when (nodeFs) {
                    is NodeFs.File -> {
                        notes[relativePath] = NoteHeader(
                            relativePath = relativePath,
                            lastModifiedTimeMillis = nodeFs.lastModifiedTime().toMillis(),
                            id = generateUid(),
                            fileName = nodeFs.fullName,
                        )
                    }

                    is NodeFs.Folder -> {
                        folders[relativePath] = NoteFolder.new(relativePath = relativePath)
                        progressCb?.invoke(Progress.ReadingRepo(relativePath))
                        readFolder(nodeFs)
                    }
                }
            }
        }

        readFolder(rootFs)

        _state.value = IndexState(
            rootPath = rootPath,
            notes = notes,
            folders = folders,
            reads = _state.value.reads + 1,
        )

        Log.i(
            TAG,
            "rebuild: ${notes.size} files in ${folders.size} folders, " +
                    "${SystemClock.elapsedRealtime() - startedAt} ms"
        )
    }

    fun clear() {
        _state.value = IndexState()
        entries.clear()
        undated.clear()
    }

    fun loadNote(relativePath: String): Note? {
        val state = _state.value
        val header = state.notes[relativePath] ?: return null

        val file = NodeFs.File.fromPath(state.rootPath, relativePath)
        if (!file.exist()) return null

        return Note(
            relativePath = relativePath,
            content = if (file.fileSize() > LIMIT_FILE_SIZE) "" else file.readText(),
            lastModifiedTimeMillis = header.lastModifiedTimeMillis,
            id = header.id,
        )
    }

    fun putNote(note: Note) = update { state ->
        state.copy(
            notes = state.notes + (note.relativePath to NoteHeader(
                relativePath = note.relativePath,
                lastModifiedTimeMillis = note.lastModifiedTimeMillis,
                id = note.id,
                fileName = note.fileName,
            ))
        )
    }

    fun putHeaders(headers: List<NoteHeader>) = update { state ->
        state.copy(notes = state.notes + headers.associateBy { it.relativePath })
    }

    fun removeNotesAt(relativePaths: List<String>) = update { state ->
        state.copy(notes = state.notes - relativePaths.toSet())
    }

    fun moveNote(oldRelativePath: String, note: Note) = update { state ->
        state.copy(
            notes = state.notes - oldRelativePath + (note.relativePath to NoteHeader(
                relativePath = note.relativePath,
                lastModifiedTimeMillis = note.lastModifiedTimeMillis,
                id = note.id,
                fileName = note.fileName,
            ))
        )
    }

    fun moveNotes(moves: Map<String, String>) = update { state ->
        state.copy(
            notes = state.notes - moves.keys + moves.mapNotNull { (from, to) ->
                state.notes[from]?.let { to to it.at(to) }
            }
        )
    }

    fun putFolder(noteFolder: NoteFolder) = update { state ->
        state.copy(folders = state.folders + (noteFolder.relativePath to noteFolder))
    }

    fun removeFolders(noteFolders: List<NoteFolder>) = update { state ->
        val prefixes = noteFolders.map { it.relativePath }

        state.copy(
            notes = state.notes.filterKeys { path -> prefixes.none { path.isUnder(it) } },
            folders = state.folders.filterKeys { path ->
                prefixes.none { path == it || path.isUnder(it) }
            },
        )
    }

    fun moveFolder(noteFolder: NoteFolder, newRelativePath: String) = update { state ->
        val oldPath = noteFolder.relativePath

        fun moved(path: String) = movedUnder(path, oldPath, newRelativePath)

        val notes = state.notes.mapKeys { (path, _) ->
            if (path.isUnder(oldPath)) moved(path) else path
        }.mapValues { (path, header) ->
            if (path == header.relativePath) header else header.at(path)
        }

        val folders = state.folders.mapKeys { (path, _) ->
            if (path == oldPath || path.isUnder(oldPath)) moved(path) else path
        }.mapValues { (path, folder) ->
            if (path == folder.relativePath) folder else folder.copy(relativePath = path)
        }

        state.copy(notes = notes, folders = folders)
    }

    private fun update(f: (IndexState) -> IndexState) {
        _state.value = f(_state.value)
    }
}

private fun NoteHeader.at(relativePath: String) = NoteHeader(
    relativePath = relativePath,
    lastModifiedTimeMillis = lastModifiedTimeMillis,
    id = id,
    fileName = relativePath.substringAfterLast("/"),
)

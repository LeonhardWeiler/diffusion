package io.github.leonhardweiler.diffusion.manager

import android.util.Log
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.IndexState
import io.github.leonhardweiler.diffusion.data.index.LIMIT_FILE_SIZE
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.endsInHead
import io.github.leonhardweiler.diffusion.data.index.entryOf
import io.github.leonhardweiler.diffusion.data.index.refsIn
import io.github.leonhardweiler.diffusion.data.index.remindersIn
import io.github.leonhardweiler.diffusion.data.index.streamOf
import io.github.leonhardweiler.diffusion.data.index.writtenAt
import io.github.leonhardweiler.diffusion.data.index.writtenIn
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.data.index.NoteHeader
import io.github.leonhardweiler.diffusion.utils.toResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private const val TAG = "ReadEntries"

private const val HEAD_BYTES = 2_000

internal fun RepoSession.readEntries(state: IndexState): Flow<List<Entry>> = flow {
    val notes = state.notes.values
    val known = noteIndex.entries
    val undated = noteIndex.undated

    suspend fun show() = streamOf(
        dated = notes.mapNotNull { note ->
            (writtenIn(note.fileName) ?: undated[note.fileName])?.let { note to it }
        },
        known = known,
        read = { files -> readFiles(state.rootPath, files).also { known += it } },
        emit = { emit(it) },
    )

    show()

    val unknown = notes.filter { writtenIn(it.fileName) == null && it.fileName !in undated }
    known += readFiles(
        rootPath = state.rootPath,
        files = unknown
            .filter { known[it.relativePath]?.first != it.lastModifiedTimeMillis }
            .map { it to writtenAt(it.lastModifiedTimeMillis) },
    )

    // before the commits are asked for, as those may wait for a whole sync
    if (state.reads > 0) reminders.value = remindersIn(notes.mapNotNull { known[it.relativePath]?.second })

    if (unknown.isEmpty()) return@flow

    val committed = gitManager.firstCommitTimes(unknown.mapTo(HashSet()) { it.fileName })
    unknown.forEach { note ->
        val written = writtenAt(committed[note.fileName] ?: note.lastModifiedTimeMillis)
        undated[note.fileName] = written
        known[note.relativePath]?.let { (time, entry) ->
            known[note.relativePath] = time to entry.copy(written = written)
        }
    }

    show()
}

private suspend fun readFiles(
    rootPath: String,
    files: List<Pair<NoteHeader, Written>>,
): Map<String, Pair<Long, Entry>> = coroutineScope {
    files.map { (header, written) ->
        async(Dispatchers.IO) { header.relativePath to (header.lastModifiedTimeMillis to readEntry(rootPath, header, written)) }
    }.awaitAll().toMap()
}

internal fun readEntry(rootPath: String, header: NoteHeader, written: Written): Entry {
    if (!header.isNote()) return entryOf(header, written, head = null)

    val file = NodeFs.File.fromPath(rootPath, header.relativePath)

    return toResult {
        val start = file.readHead(HEAD_BYTES)
        // a character that does not fit is missing at the end
        val isCut = start.encodeToByteArray().size > HEAD_BYTES - 4
        // the names of many files
        val head = if (isCut && endsInHead(start)) file.readHead(HEAD_BYTES * 16) else start
        val entry = entryOf(header, written, head)

        if (!isCut) entry
        else entry.copy(
            isCut = true,
            linksTo = if (file.fileSize() > LIMIT_FILE_SIZE) entry.linksTo
            else refsIn(file.readText()).mapTo(HashSet()) { it.fileName },
        )
    }
        .onFailure { Log.w(TAG, "could not read ${header.relativePath}") }
        .getOrElse { entryOf(header, written, head = "") }
}

package io.github.leonhardweiler.diffusion.data.index

import android.util.Log
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.manager.isExtensionSupported
import io.github.leonhardweiler.diffusion.ui.model.FolderModel
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

private const val TAG = "IndexQueries"

private const val READS_AT_ONCE = 64

/** By id, taken at the last sort, so a save never moves a row under the finger. */
fun IndexState.sortDatesNow(): Map<Int, Long> =
    notes.values.associate { it.id to it.lastModifiedTimeMillis }

fun IndexState.notesIn(
    folderPath: String,
    sortDates: Map<Int, Long> = emptyMap()
): List<NoteHeader> =
    notes.values
        .filter { it.parentPath() == folderPath }
        .sortedWith(byDate(sortDates))

fun IndexState.foldersIn(
    folderPath: String,
    sortDates: Map<Int, Long> = emptyMap()
): List<FolderModel> =
    folders.values
        .filter { it.relativePath.isNotEmpty() && parentOf(it.relativePath) == folderPath }
        .map { folder ->
            var count = 0
            var newest = 0L

            notes.values.forEach { note ->
                if (!note.relativePath.isUnder(folder.relativePath)) return@forEach

                count++
                newest = maxOf(newest, note.sortDate(sortDates))
            }

            FolderModel(
                noteFolder = folder,
                noteCount = count,
                lastModifiedTimeMillis = newest,
            )
        }
        .sortedWith(byFolderDate)

/** Names first, then text, growing at the end only, so no row moves while files are read. */
fun IndexState.search(
    folderPath: String,
    query: String,
    sortDates: Map<Int, Long> = emptyMap()
): Flow<List<NoteHeader>> = flow {
    val needle = query.trim()
    if (needle.isEmpty()) return@flow emit(notesIn(folderPath, sortDates))

    val (named, others) = notes.values
        .filter { folderPath.isEmpty() || it.relativePath.isUnder(folderPath) }
        .sortedWith(byDate(sortDates))
        .partition { it.fileName.contains(needle, ignoreCase = true) }

    var found = named
    emit(found)

    others.chunked(READS_AT_ONCE).forEach { chunk ->
        val hits = coroutineScope {
            chunk.map { async { it.holdsText(rootPath, needle) } }.awaitAll()
        }

        if (hits.any { it }) {
            found = found + chunk.filterIndexed { i, _ -> hits[i] }
            emit(found)
        }
    }
}.flowOn(Dispatchers.IO)

private fun NoteHeader.holdsText(rootPath: String, needle: String): Boolean {
    if (!isExtensionSupported(extension())) return false

    val file = NodeFs.File.fromPath(rootPath, relativePath)

    return runCatching {
        if (file.fileSize() > LIMIT_FILE_SIZE) return false
        file.readText().contains(needle, ignoreCase = true)
    }.getOrElse {
        Log.d(TAG, "could not read ${file.path}: ${it.message}")
        false
    }
}

private fun NoteHeader.sortDate(sortDates: Map<Int, Long>): Long =
    sortDates[id] ?: lastModifiedTimeMillis

private fun byDate(sortDates: Map<Int, Long>) =
    compareByDescending<NoteHeader> { it.sortDate(sortDates) }.thenBy { it.relativePath }

private val byFolderDate = compareByDescending<FolderModel> { it.lastModifiedTimeMillis }
    .thenBy { it.noteFolder.relativePath }

internal fun String.isUnder(folderPath: String): Boolean =
    if (folderPath.isEmpty()) isNotEmpty() else startsWith("$folderPath/")

private fun NoteHeader.parentPath(): String = parentOf(relativePath)

private fun parentOf(path: String): String =
    path.substringBeforeLast("/", missingDelimiterValue = "")

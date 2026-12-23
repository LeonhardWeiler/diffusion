package io.github.leonhardweiler.diffusion.manager

import android.util.Log
import io.github.leonhardweiler.diffusion.data.index.NoteHeader
import io.github.leonhardweiler.diffusion.data.index.isPhoto
import io.github.leonhardweiler.diffusion.data.index.isRecording
import io.github.leonhardweiler.diffusion.data.index.nextToRecognise
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.utils.toResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

private const val TAG = "Recogniser"

private const val RECOGNISED = ".git/diffusion-recognised"

private const val WRITING = ".git/diffusion-recognised-write"

private const val READS_AT_ONCE = 64

/** No file of this kind can be read for now. */
internal class NotNow(reason: String) : Exception(reason)

/** Finds out what photos and recordings say, one after the other while the app is seen. */
class Recogniser(private val repoManager: RepoManager, private val speech: SpeechReader) {
    private val isPaused = MutableStateFlow(true)

    /** The paths of what failed, until the app is opened again. */
    private val skipped = MutableStateFlow(emptySet<String>())

    fun resume() {
        skipped.value = emptySet()
        isPaused.value = false
    }

    /** What is being read is still finished, else a long recording would start over each time. */
    fun pause() {
        isPaused.value = true
    }

    suspend fun keepUpToDate(): Nothing = repoManager.active.collectLatest { repo ->
        repo.loadRecognised()

        while (true) {
            isPaused.first { !it }
            val note = combine(repo.noteIndex.state, repo.recognised, skipped) { index, recognised, skipped ->
                nextToRecognise(index.notes.values, recognised, skipped)
            }.filterNotNull().first()

            recognise(repo, note)
        }
    }

    private suspend fun recognise(repo: RepoSession, note: NoteHeader): Unit = withContext(Dispatchers.IO) {
        val path = "${repo.path}/${note.relativePath}"

        val text = toResult { repo.storedFor(note).takeIf { it.exist() }?.readText() }.getOrNull()
            ?: try {
                val read = if (isPhoto(note.fileName)) textInPhoto(path) else speech.textIn(path)
                read?.also { repo.store(note, it) }
            } catch (e: NotNow) {
                Log.i(TAG, "later: ${e.message}")
                val isSameKind = if (isPhoto(note.fileName)) ::isPhoto else ::isRecording
                skipped.update { it + repo.noteIndex.state.value.notes.keys.filter(isSameKind) }
                null
            }

        if (text == null) skipped.update { it + note.relativePath }
        else repo.recognised.update { it + (note.relativePath to (note.lastModifiedTimeMillis to text)) }
    }
}

/** The size tells files of the same name apart, and a file from what it was before a sync. A new tag changes neither. */
private fun RepoSession.storedFor(note: NoteHeader): NodeFs.File {
    val size = NodeFs.File.fromPath(path, note.relativePath).fileSize()

    return NodeFs.File.fromPath(path, "$RECOGNISED/$size ${note.fileName}")
}

private suspend fun RepoSession.store(note: NoteHeader, text: String) {
    NodeFs.Folder.fromPath(path, RECOGNISED).create()
    toResult { storedFor(note).write(text, temp = NodeFs.File.fromPath(path, WRITING)).getOrThrow() }
        .onFailure { Log.w(TAG, "could not keep what was recognised") }
}

/** What belongs to no file any more is deleted. */
private suspend fun RepoSession.loadRecognised(): Unit = withContext(Dispatchers.IO) {
    val notes = noteIndex.state.first { it.reads > 0 }.notes.values
        .filter { isPhoto(it.fileName) || isRecording(it.fileName) }
    val used = HashSet<String>()

    notes.chunked(READS_AT_ONCE).forEach { chunk ->
        val stored = coroutineScope {
            chunk.map { note ->
                async {
                    toResult { storedFor(note).takeIf { it.exist() }?.let { Triple(note, it.fullName, it.readText()) } }
                        .getOrNull()
                }
            }.awaitAll()
        }.filterNotNull()

        stored.mapTo(used) { (_, name) -> name }
        recognised.update { known ->
            known + stored.map { (note, _, text) -> note.relativePath to (note.lastModifiedTimeMillis to text) }
        }
    }

    val folder = NodeFs.Folder.fromPath(path, RECOGNISED)
    if (folder.exist()) folder.forEachNodeFs { if (it.fullName !in used) it.delete() }
}

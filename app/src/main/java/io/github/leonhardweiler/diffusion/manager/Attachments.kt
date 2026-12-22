package io.github.leonhardweiler.diffusion.manager

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.attachmentName
import io.github.leonhardweiler.diffusion.data.index.freeName
import io.github.leonhardweiler.diffusion.data.index.generateUid
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.utils.toResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

private const val TAG = "Attachments"

internal const val ATTACHED = ".git/diffusion-attached"

private const val ATTACHING = ".git/diffusion-attaching"

private const val TAKING = ".git/diffusion-taking"

/** GitHub takes no larger ones, and then the push of every note fails. */
const val LIMIT_ATTACHMENT_SIZE = 100_000_000L

private class TooLarge : Exception()

/** [name] is null until the whole file is here. */
data class Attached(val id: Int, val name: String?)

/** The files that go out with the draft. What is in the folder is attached, so they outlive the process. */
class Attachments(private val repoPath: String, private val env: RepoEnvironment) {
    private val _files = MutableStateFlow(emptyList<Attached>())
    val files: StateFlow<List<Attached>> = _files

    private val naming = Mutex()

    private var isLoaded = false

    private fun fileOf(name: String) = NodeFs.File.fromPath(repoPath, "$ATTACHED/$name")

    suspend fun load(): Unit = withContext(Dispatchers.IO) {
        naming.withLock {
            if (isLoaded) return@withLock

            NodeFs.Folder.fromPath(repoPath, ATTACHING).delete()
            moveTaken()

            val left = buildList {
                val folder = NodeFs.Folder.fromPath(repoPath, ATTACHED)
                if (folder.exist()) folder.forEachNodeFs { if (it is NodeFs.File) add(it) }
            }
            _files.value = left.sortedBy { it.lastModifiedTime() }.map { Attached(generateUid(), it.fullName) }
            isLoaded = true
        }
    }

    /** Where the camera and the recorder write to. [addTaken] attaches it, or [load] if the process ended. */
    suspend fun newTaken(name: String): File = withContext(Dispatchers.IO) {
        addTaken()
        NodeFs.Folder.fromPath(repoPath, TAKING).create()
        File(repoPath, "$TAKING/$name")
    }

    suspend fun addTaken(): Unit = withContext(Dispatchers.IO) {
        naming.withLock {
            if (!isLoaded) return@withLock

            val taken = moveTaken().map { Attached(generateUid(), it) }
            _files.update { it + taken }
        }
    }

    /** The camera leaves an empty file if nothing was taken. */
    private suspend fun moveTaken(): List<String> = buildList {
        val folder = NodeFs.Folder.fromPath(repoPath, TAKING)
        if (folder.exist()) folder.forEachNodeFs { taken ->
            if (taken.fileSize() == 0L) return@forEachNodeFs

            val name = freeName(taken.fullName) { fileOf(it).exist() }
            taken.moveTo(fileOf(name).path)
                .onSuccess { add(name) }
                .onFailure { Log.e(TAG, "could not attach what was taken", it) }
        }
    }

    fun pathOf(name: String): String = fileOf(name).path

    /** Only after [load]. Copied at once, as [uri] can only be read for as long as the activity lives. */
    fun add(uri: Uri) {
        val file = Attached(generateUid(), name = null)
        _files.update { it + file }

        env.appScope.launch {
            var shownName: String? = null

            runCatching {
                check(isForeign(uri)) { "this address is not allowed" }
                val resolver = env.context.contentResolver
                shownName = toResult {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()
                val extension = resolver.getType(uri)?.let(MimeTypeMap.getSingleton()::getExtensionFromMimeType)

                val input = resolver.openInputStream(uri) ?: error("nothing to read")
                input.use { copy(file, it, attachmentName(shownName, extension)) }
            }.onFailure { cause ->
                if (!isWanted(file)) return@onFailure
                _files.update { it - file }

                Log.e(TAG, "could not attach a file", cause)
                val name = shownName ?: env.uiHelper.getString(R.string.a_file)
                env.uiHelper.makeToast(
                    if (cause is TooLarge) env.uiHelper.getString(R.string.error_attachment_too_large, name)
                    else env.uiHelper.getString(R.string.error_attach, name, cause.message)
                )
            }
        }
    }

    // Read with the rights of this app: any other uri could make it copy its own private files into the repository.
    private fun isForeign(uri: Uri) = uri.scheme == ContentResolver.SCHEME_CONTENT &&
            uri.authority?.substringAfterLast('@') != "${env.context.packageName}.fileprovider"

    private fun isWanted(file: Attached) = _files.value.any { it.id == file.id }

    private suspend fun copy(file: Attached, input: InputStream, wantedName: String) {
        val part = NodeFs.File.fromPath(repoPath, "$ATTACHING/${file.id}")

        try {
            part.writeFrom(input) { size ->
                if (size > LIMIT_ATTACHMENT_SIZE) throw TooLarge()
                isWanted(file)
            }.getOrThrow() ?: return

            naming.withLock {
                val name = freeName(wantedName) { fileOf(it).exist() }
                part.moveTo(fileOf(name).path).getOrThrow()

                _files.update { now -> now.map { if (it.id == file.id) it.copy(name = name) else it } }
                if (!isWanted(file)) fileOf(name).delete()
            }
        } finally {
            part.delete()
        }
    }

    fun remove(file: Attached) {
        val before = _files.getAndUpdate { now -> now.filterNot { it.id == file.id } }
        val name = before.find { it.id == file.id }?.name

        if (name != null) env.appScope.launch { fileOf(name).delete() }
    }

    /** They stay in the folder until [StorageManager.createMessage] takes them out. */
    fun take(): List<String> = _files.getAndUpdate { now -> now.filter { it.name == null } }.mapNotNull { it.name }

    fun putBack(names: List<String>) = _files.update { now ->
        names.filter { fileOf(it).exist() }.map { Attached(generateUid(), it) } + now
    }
}

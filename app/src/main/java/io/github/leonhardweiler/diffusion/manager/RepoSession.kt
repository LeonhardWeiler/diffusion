package io.github.leonhardweiler.diffusion.manager

import io.github.leonhardweiler.diffusion.data.index.tagOf
import io.github.leonhardweiler.diffusion.data.repo.withHues
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import android.util.Log
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.NoteIndex
import io.github.leonhardweiler.diffusion.data.index.Recognised
import io.github.leonhardweiler.diffusion.data.index.Reminder
import io.github.leonhardweiler.diffusion.data.index.holdingFiles
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.data.repo.RepoStore
import io.github.leonhardweiler.diffusion.data.repo.repoNameOf
import io.github.leonhardweiler.diffusion.ui.model.Cred
import io.github.leonhardweiler.diffusion.ui.model.GitAuthor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

private const val TAG = "RepoSession"

class RepoSession(
    val id: String,
    val path: String,
    private val env: RepoEnvironment,
) {
    companion object {
        fun none(env: RepoEnvironment) = RepoSession(id = "", path = "", env = env)
    }

    val exists: Boolean get() = id.isNotEmpty()

    val name: String get() = repoNameOf(path)

    val prefs: RepoStore.RepoPrefs = env.store.prefsOf(id)

    val noteIndex: NoteIndex = NoteIndex()

    val gitManager: GitManager = GitManager(env.context, env.uiHelper)

    /** Null until everything was read. Only kept up to date while somebody collects [entries]. */
    val reminders = MutableStateFlow<List<Reminder>?>(null)

    /** All of them once read, the newest first. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val entries: StateFlow<List<Entry>> = noteIndex.state
        .flatMapLatest(::readEntries)
        .map(::holdingFiles)
        .flowOn(Dispatchers.Default)
        .stateIn(env.appScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** A tag keeps its hue once it has one, also while no entry has it. */
    val tagHues: StateFlow<Map<String, Int>> = combine(
        prefs.tagHues,
        noteIndex.state.map { it.notes.keys.mapNotNullTo(HashSet(), ::tagOf) }.distinctUntilChanged(),
    ) { known, tags ->
        withHues(known, tags).also { hues ->
            if (hues.size > known.size) prefs.changeTagHues { withHues(it, tags) }
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(env.appScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val storageManager: StorageManager by lazy { StorageManager(this, env) }

    val attachments: Attachments by lazy { Attachments(path, env) }

    val recognised = MutableStateFlow<Recognised>(emptyMap())

    @Volatile
    var showsItsNotes: Boolean = false

    suspend fun remoteUrl(): String = prefs.remoteUrl.get()

    suspend fun syncsByItself(): Boolean = prefs.syncOnOpenAndClose.get()

    suspend fun gitAuthor(): GitAuthor = GitAuthor(
        name = prefs.authorName.get(),
        email = prefs.authorEmail.get(),
    )

    suspend fun cred(): Cred? = env.keyStore.get(prefs.sshKeyId.get())?.cred()

    suspend fun open(): Boolean {
        if (!exists) return false
        if (gitManager.isRepoInitialized) return true

        if (!NodeFs.Folder.fromPath(path).exist()) {
            Log.w(TAG, "$id: $path is not there")
            return false
        }

        return gitManager.openRepo(path).isSuccess
    }

    suspend fun close() {
        gitManager.closeRepo()
        noteIndex.clear()
        recognised.value = emptyMap()
        showsItsNotes = false
    }

    suspend fun startShowingItsNotes(progressCb: ((Progress) -> Unit)? = null) {
        showsItsNotes = true

        storageManager.rebuildIndex(progressCb)
    }

    suspend fun applyGitAuthorDefaults() {
        val signature = gitManager.currentSignature() ?: return

        if (!prefs.authorName.get().isUsable()) {
            signature.name.takeIf { it.isUsable() }?.let { prefs.authorName.update(it) }
        }

        if (!prefs.authorEmail.get().isUsable()) {
            signature.email.takeIf { it.isUsable() }?.let { prefs.authorEmail.update(it) }
        }
    }

    private fun String?.isUsable() = !isNullOrBlank() && this != "null"

    override fun toString(): String = "RepoSession($id, $path)"
}

package io.github.leonhardweiler.diffusion.manager

import android.util.Log
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.ui.model.Cred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.Result.Companion.failure
import kotlin.Result.Companion.success

private const val TAG = "RepoSync"

private const val RETRY_AFTER_NETWORK_FAILURE_MS = 1_500L

/** Holds [files], the lock every note write takes, only while it touches the working tree. */
internal class RepoSync(
    private val repo: RepoSession,
    private val env: RepoEnvironment,
    private val files: Mutex,
    private val refreshLocalChanges: suspend () -> Unit,
    private val rebuildIndex: suspend () -> Unit,
) {
    private val gitManager: GitManager get() = repo.gitManager

    private val _state: MutableStateFlow<SyncState> = MutableStateFlow(SyncState.Idle)
    val state: StateFlow<SyncState> = _state

    private var announceErrors = true

    fun announceStart() {
        _state.value = SyncState.Starting
    }

    suspend fun run(announceErrors: Boolean): Result<Unit> {
        Log.d(TAG, "sync")

        // leaving the app during the setup must leave no error behind
        if (!gitManager.isRepoInitialized) {
            Log.d(TAG, "sync: no repository open")
            _state.emit(SyncState.Idle)
            return success(Unit)
        }

        this.announceErrors = announceErrors

        files.withLock { gitManager.commitAll(repo.gitAuthor()) }.onFailure { err ->
            fail(err.message)
            return failure(err)
        }

        return exchange()
    }

    private suspend fun exchange(): Result<Unit> {
        var hasRemote = repo.remoteUrl().isNotEmpty()
        val cred = repo.cred()
        var isError = false

        if (hasRemote && !env.awaitOnline(!announceErrors && repo.prefs.syncOnlyOnWifi.get())) {
            hasRemote = false

            if (announceErrors) {
                fail(env.uiHelper.getString(R.string.error_no_network))
            } else {
                Log.d(TAG, "sync: no network, and nobody asked")
            }
        }

        if (hasRemote) {
            pushOrPull(cred).onFailure { err ->
                isError = true
                reportFailure(err)
            }
        }

        refreshLocalChanges()

        if (hasRemote && !isError) {
            _state.emit(SyncState.Ok)
        } else if (_state.value is SyncState.Starting) {
            _state.emit(SyncState.Idle)
        }

        return success(Unit)
    }

    /** A push only goes through if the remote has nothing new, so mostly 1 connection is enough. */
    private suspend fun pushOrPull(cred: Cred?): Result<Unit> {
        if (gitManager.isUnpushed()) {
            _state.emit(SyncState.Push)
            val pushed = retried { gitManager.push(cred) }
            if (pushed.isSuccess || pushed.isNetworkFailure()) return pushed
        }

        _state.emit(SyncState.Pull)
        retried { gitManager.fetch(cred) }.fold({ merge() }, { failure(it) }).onFailure { return failure(it) }

        if (!gitManager.isUnpushed()) return success(Unit)
        _state.emit(SyncState.Push)
        return gitManager.push(cred)
    }

    /** A network is reported as validated a moment before names resolve. */
    private suspend fun retried(call: suspend () -> Result<Unit>): Result<Unit> {
        val first = call()
        if (!first.isNetworkFailure()) return first

        Log.d(TAG, "no network yet, trying once more")
        delay(RETRY_AFTER_NETWORK_FAILURE_MS)
        return call()
    }

    private suspend fun merge(): Result<Unit> = files.withLock {
        val merged = gitManager.mergeFetched(repo.gitAuthor())
        // a conflict is written into the notes too
        val wroteNotes = merged.getOrElse { it is GitException && it.type == GitExceptionType.MergeConflict }

        if (wroteNotes && repo.showsItsNotes) rebuildIndex()
        merged.map { }
    }

    private suspend fun fail(message: String?) {
        _state.emit(SyncState.Error(message, announce = announceErrors))
    }

    private suspend fun reportFailure(err: Throwable) {
        val transient = !announceErrors &&
                err is GitException &&
                err.type == GitExceptionType.NetworkUnreachable

        if (transient) {
            Log.d(TAG, "sync: no network, and nobody asked")
            _state.emit(SyncState.Idle)
            return
        }

        fail(err.message)
    }

    private fun Result<*>.isNetworkFailure(): Boolean =
        (exceptionOrNull() as? GitException)?.type == GitExceptionType.NetworkUnreachable
}

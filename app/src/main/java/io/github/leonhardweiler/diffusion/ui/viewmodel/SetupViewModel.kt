package io.github.leonhardweiler.diffusion.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.data.repo.RepoConfig
import io.github.leonhardweiler.diffusion.data.repo.StoredSshKey
import io.github.leonhardweiler.diffusion.helper.SshKeyValidation
import io.github.leonhardweiler.diffusion.helper.UiHelper
import io.github.leonhardweiler.diffusion.manager.Progress
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.ui.model.Cred
import io.github.leonhardweiler.diffusion.ui.model.StorageConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.Result.Companion.failure

private const val TAG = "SetupViewModel"

private const val GIT_DIR = ".git"

class SetupViewModel : ViewModel() {
    private val repoManager = MyApp.appModule.repoManager
    private val keyStore = MyApp.appModule.sshKeyStore
    val uiHelper: UiHelper = MyApp.appModule.uiHelper

    private val appScope = MyApp.appModule.appScope

    private val _initState: MutableStateFlow<InitState> = MutableStateFlow(InitState.Idle)
    val initState: StateFlow<InitState> = _initState.asStateFlow()

    private val _storedSshKeys: MutableStateFlow<List<StoredSshKey>> = MutableStateFlow(emptyList())

    val storedSshKeys: StateFlow<List<StoredSshKey>> = _storedSshKeys.asStateFlow()

    init {
        viewModelScope.launch {
            _storedSshKeys.value = keyStore.all()
                .filter { SshKeyValidation.isKeyPair(it.publicKey, it.privateKey) }
        }
    }

    @Volatile
    private var draft: RepoSession? = null

    private suspend fun draftFor(path: String): RepoSession {
        draft?.let { existing ->
            if (existing.path == path) return existing
            existing.close()
        }

        return repoManager.draft(path).also { draft = it }
    }

    @Volatile
    private var repoIsAlreadyOnDevice = false

    @Volatile
    private var shouldCancel = false

    fun cancelClone(): Boolean {
        if (repoIsAlreadyOnDevice) {
            _initState.value = InitState.Idle
            return true
        }

        if (draft?.gitManager?.isRepoInitialized == true) {
            return false
        }
        shouldCancel = true
        return true
    }

    fun openRepo(
        storageConfig: StorageConfiguration,
        onRemoteFound: (String) -> Unit,
        onNoRemote: () -> Unit,
    ) {
        appScope.launch {
            _initState.value = InitState.OpeningRepo

            val folder = NodeFs.Folder.fromPath(storageConfig.repoPath())

            if (!folder.exist()) {
                uiHelper.makeToast(uiHelper.getString(R.string.error_path_not_directory))
                _initState.value = InitState.Idle
                return@launch
            }

            if (!NodeFs.Folder.fromPath(folder.path, GIT_DIR).exist()) {
                uiHelper.makeToast(uiHelper.getString(R.string.error_not_a_repository))
                _initState.value = InitState.Idle
                return@launch
            }

            val session = draftFor(storageConfig.repoPath())

            session.gitManager.openRepo(session.path).onFailure {
                uiHelper.makeToast(it.message)
                _initState.value = InitState.Idle
                return@launch
            }

            session.gitManager.applyCommitTimestamps()

            val remoteUrl = session.gitManager.remoteUrl().orEmpty()
            session.applyGitAuthorDefaults()

            repoIsAlreadyOnDevice = true
            _initState.value = InitState.Idle
            withContext(Dispatchers.Main) {
                if (remoteUrl.isEmpty()) onNoRemote() else onRemoteFound(remoteUrl)
            }
        }
    }

    fun checkPathForClone(repoPath: String): Result<Unit> {
        repoIsAlreadyOnDevice = false

        val result = NodeFs.Folder.fromPath(repoPath).isEmptyDirectory()
        result.onFailure {
            uiHelper.makeToast(it.message)
        }
        return result
    }

    private fun discardPartialClone(storageConfig: StorageConfiguration) {
        val folder = NodeFs.Folder.fromPath(storageConfig.repoPath())

        folder.delete().onFailure {
            Log.e(TAG, "could not discard the partial clone: ${it.message}")
            return
        }
        folder.create().onFailure {
            Log.e(TAG, "could not recreate the repo directory: ${it.message}")
        }
    }

    fun cloneRepo(
        storageConfig: StorageConfiguration,
        remoteUrl: String,
        cred: Cred?,
        onSuccess: () -> Unit
    ) {
        appScope.launch {
            shouldCancel = false

            val session = draftFor(storageConfig.repoPath())

            val ready = if (repoIsAlreadyOnDevice) {
                session.gitManager.setRemoteUrl(remoteUrl)
                    .fold({ syncOnce(session, cred) }, { failure(it) })
            } else {
                clone(session, storageConfig, remoteUrl, cred)
            }

            ready.onFailure {
                _initState.value =
                    if (shouldCancel) InitState.Idle else InitState.Error(it.message)
                return@launch
            }

            adopt(session, remoteUrl, cred)
            withContext(Dispatchers.Main) { onSuccess() }
        }
    }

    private suspend fun clone(
        session: RepoSession,
        storageConfig: StorageConfiguration,
        remoteUrl: String,
        cred: Cred?,
    ): Result<Unit> {
        storageConfig.prepareStorageRepoPath().onFailure { return failure(it) }
        NodeFs.Folder.fromPath(session.path).isEmptyDirectory().onFailure { return failure(it) }

        _initState.value = InitState.Cloning(0)

        val cloned = session.gitManager.cloneRepo(
            repoPath = session.path,
            repoUrl = remoteUrl,
            cred = cred,
            progressCallback = {
                _initState.value = InitState.Cloning(it)
                !shouldCancel
            }
        )
        if (cloned.isSuccess && !shouldCancel) return cloned

        discardPartialClone(storageConfig)
        return failure(cloned.exceptionOrNull() ?: CancellationException())
    }

    fun finishWithoutRemote(storageConfig: StorageConfiguration, onSuccess: () -> Unit) {
        appScope.launch {
            _initState.value = InitState.OpeningRepo

            adopt(draftFor(storageConfig.repoPath()), remoteUrl = "", cred = null)
            withContext(Dispatchers.Main) { onSuccess() }
        }
    }

    private suspend fun adopt(session: RepoSession, remoteUrl: String, cred: Cred?) {
        val keyId = (cred as? Cred.Ssh)?.let { keyStore.put(it) }.orEmpty()

        repoManager.adopt(
            session,
            RepoConfig(
                id = session.id,
                path = session.path,
                remoteUrl = remoteUrl,
                sshKeyId = keyId,
            )
        )

        session.applyGitAuthorDefaults()

        session.startShowingItsNotes(progressCb = {
            when (it) {
                is Progress.ReadingRepo -> _initState.value = InitState.ReadingRepo(it.path)
            }
        })

        draft = null
        _initState.value = InitState.Idle
    }

    private suspend fun syncOnce(session: RepoSession, cred: Cred?): Result<Unit> {
        _initState.value = InitState.SyncingRepo

        val git = session.gitManager

        git.commitAll(session.gitAuthor()).onFailure { return failure(it) }
        git.fetch(cred).onFailure { return failure(it) }
        git.mergeFetched(session.gitAuthor()).onFailure { return failure(it) }

        return git.push(cred)
    }
}

package io.github.leonhardweiler.diffusion.manager

import android.content.Context
import android.util.Log
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.helper.UiHelper
import io.github.leonhardweiler.diffusion.manager.git.GitEnvironment
import io.github.leonhardweiler.diffusion.manager.git.MergeConflictException
import io.github.leonhardweiler.diffusion.manager.git.UnresolvedConflictException
import io.github.leonhardweiler.diffusion.manager.git.applyCommitTimestamps
import io.github.leonhardweiler.diffusion.manager.git.cloneRepository
import io.github.leonhardweiler.diffusion.manager.git.commitAll
import io.github.leonhardweiler.diffusion.manager.git.fetch
import io.github.leonhardweiler.diffusion.manager.git.firstCommitTimes
import io.github.leonhardweiler.diffusion.manager.git.isChange
import io.github.leonhardweiler.diffusion.manager.git.isUnmerged
import io.github.leonhardweiler.diffusion.manager.git.isUnpushed
import io.github.leonhardweiler.diffusion.manager.git.lastCommit
import io.github.leonhardweiler.diffusion.manager.git.mergeFetched
import io.github.leonhardweiler.diffusion.manager.git.openRepository
import io.github.leonhardweiler.diffusion.manager.git.push
import io.github.leonhardweiler.diffusion.manager.git.remoteUrl
import io.github.leonhardweiler.diffusion.manager.git.setRemoteUrl
import io.github.leonhardweiler.diffusion.manager.git.signature
import io.github.leonhardweiler.diffusion.ui.model.Cred
import io.github.leonhardweiler.diffusion.ui.model.GitAuthor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import java.io.File
import java.io.IOException
import kotlin.Result.Companion.failure
import kotlin.Result.Companion.success

class GitManager(private val context: Context, private val uiHelper: UiHelper) {
    companion object {
        private const val TAG = "GitManager"
        private const val FALLBACK_MESSAGE = "Sync from Diffusion"
    }

    private val locker = Mutex()

    /** Fetch and push hold only this one, so a slow remote stops nothing else. */
    private val networkLocker = Mutex()

    @Volatile
    var isRepoInitialized = false
        private set

    @Volatile
    private var git: Git? = null

    private fun requireGit(): Git =
        git ?: throw GitException(GitExceptionType.RepoNotInit)

    private suspend fun <T> safelyAccessGit(
        lock: Mutex = locker,
        f: suspend () -> T
    ): Result<T> = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                GitEnvironment.install(context.filesDir)
                success(f())
            } catch (e: Exception) {
                val failure = asGitException(e)

                if (failure.type == GitExceptionType.NetworkUnreachable) {
                    Log.i(TAG, "no network")
                } else {
                    Log.e(TAG, "git call failed: ${withoutMessages(e)}")
                }
                failure(failure)
            }
        }
    }

    private fun asGitException(e: Exception): GitException = when {
        e is GitException -> e

        e is MergeConflictException -> GitException(
            GitExceptionType.MergeConflict,
            uiHelper.getString(R.string.error_merge_conflict, e.paths.joinToString(", "))
        )

        e is UnresolvedConflictException -> GitException(
            GitExceptionType.UnresolvedConflict,
            uiHelper.getString(R.string.error_unresolved_conflict, e.paths.joinToString(", "))
        )

        isNetworkFailure(e) -> GitException(GitExceptionType.NetworkUnreachable, detail(e))

        else -> GitException(detail(e))
    }

    suspend fun openRepo(repoPath: String): Result<Unit> = safelyAccessGit {
        Log.d(TAG, "open repo: $repoPath")
        if (isRepoInitialized) return@safelyAccessGit

        git = try {
            openRepository(File(repoPath))
        } catch (e: IOException) {
            throw GitException(uiHelper.getString(R.string.error_open_repo, detail(e)))
        }

        isRepoInitialized = true
    }

    suspend fun cloneRepo(
        repoPath: String,
        repoUrl: String,
        cred: Cred?,
        progressCallback: (Int) -> Boolean
    ): Result<Unit> = safelyAccessGit {
        Log.d(TAG, "clone repo: $repoPath")

        if (isRepoInitialized) throw GitException(GitExceptionType.RepoAlreadyInit)

        git = try {
            cloneRepository(File(repoPath), repoUrl, cred, progressCallback)
        } catch (e: Exception) {
            if (isNetworkFailure(e)) throw e
            throw GitException(uiHelper.getString(R.string.error_clone_repo, detail(e)))
        }

        isRepoInitialized = true
    }

    suspend fun lastCommit(): Result<String?> = safelyAccessGit {
        Log.d(TAG, "last commit")
        lastCommit(requireGit().repository)
    }

    suspend fun remoteUrl(): String? = safelyAccessGit {
        Log.d(TAG, "remote url")
        remoteUrl(requireGit().repository)
    }.getOrNull()

    suspend fun setRemoteUrl(url: String): Result<Unit> = safelyAccessGit {
        Log.d(TAG, "set remote url")

        try {
            setRemoteUrl(requireGit(), url)
        } catch (e: Exception) {
            if (e is GitException) throw e
            throw GitException(uiHelper.getString(R.string.error_set_remote_url, detail(e)))
        }
    }

    suspend fun commitAll(author: GitAuthor): Result<Unit> = safelyAccessGit {
        Log.d(TAG, "commit all")
        commitChanges(requireGit(), author)
    }

    private fun commitChanges(git: Git, author: GitAuthor) {
        if (!changed(git)) return

        try {
            commitAll(git, author, FALLBACK_MESSAGE)
        } catch (e: Exception) {
            if (e is UnresolvedConflictException || e is GitException) throw e
            throw GitException(uiHelper.getString(R.string.error_commit_repo, detail(e)))
        }
    }

    suspend fun hasLocalChanges(): Result<Boolean> = safelyAccessGit {
        val git = requireGit()
        changed(git) || isUnpushed(git)
    }

    suspend fun isUnpushed(): Boolean = safelyAccessGit { isUnpushed(requireGit()) }.getOrDefault(true)

    private fun changed(git: Git): Boolean = try {
        isChange(git)
    } catch (e: Exception) {
        throw GitException(uiHelper.getString(R.string.error_commit_file_change, detail(e)))
    }

    suspend fun currentSignature(): GitAuthor? = safelyAccessGit {
        Log.d(TAG, "currentSignature")
        signature(requireGit().repository)
    }.getOrNull()?.let { GitAuthor(name = it.first, email = it.second) }

    suspend fun push(cred: Cred?): Result<Unit> = safelyAccessGit(networkLocker) {
        Log.d(TAG, "push")
        val git = requireGit()

        try {
            push(git, cred)
        } catch (e: Exception) {
            if (isNetworkFailure(e)) throw e
            throw GitException(uiHelper.getString(R.string.error_push_repo, detail(e)))
        }
    }

    suspend fun fetch(cred: Cred?): Result<Unit> = safelyAccessGit(networkLocker) {
        Log.d(TAG, "fetch")
        val git = requireGit()

        try {
            fetch(git, cred)
        } catch (e: Exception) {
            if (isNetworkFailure(e)) throw e
            throw GitException(uiHelper.getString(R.string.error_pull_repo, detail(e)))
        }
    }

    /** Commits first: a note may have been written while the fetch was running. False if there was nothing to merge. */
    suspend fun mergeFetched(author: GitAuthor): Result<Boolean> = safelyAccessGit {
        Log.d(TAG, "merge")
        val git = requireGit()
        if (!isUnmerged(git)) return@safelyAccessGit false

        commitChanges(git, author)

        try {
            mergeFetched(git, author)
            true
        } catch (e: Exception) {
            if (e is MergeConflictException) throw e
            throw GitException(uiHelper.getString(R.string.error_pull_repo, detail(e)))
        }
    }

    suspend fun applyCommitTimestamps(): Result<Unit> = safelyAccessGit {
        Log.d(TAG, "applyCommitTimestamps")
        val git = requireGit()

        try {
            applyCommitTimestamps(git)
        } catch (e: Exception) {
            Log.w(TAG, "applyCommitTimestamps: ${detail(e)}")
        }
    }

    suspend fun firstCommitTimes(fileNames: Set<String>): Map<String, Long> = safelyAccessGit {
        firstCommitTimes(requireGit(), fileNames)
    }.getOrDefault(emptyMap())

    suspend fun closeRepo() = networkLocker.withLock {
        safelyAccessGit {
            git?.close()
            git = null
            isRepoInitialized = false
        }
    }
}

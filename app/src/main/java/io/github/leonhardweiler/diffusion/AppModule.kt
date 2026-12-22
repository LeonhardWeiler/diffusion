package io.github.leonhardweiler.diffusion

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.leonhardweiler.diffusion.data.AppPreferences
import io.github.leonhardweiler.diffusion.data.repo.RepoStore
import io.github.leonhardweiler.diffusion.data.repo.SshKeyStore
import io.github.leonhardweiler.diffusion.helper.NetworkMonitor
import io.github.leonhardweiler.diffusion.helper.Shared
import io.github.leonhardweiler.diffusion.helper.UiHelper
import io.github.leonhardweiler.diffusion.manager.RepoEnvironment
import io.github.leonhardweiler.diffusion.manager.RepoManager
import io.github.leonhardweiler.diffusion.manager.RepoSession

class AppModule(val context: Context) {
    val uiHelper: UiHelper by lazy { UiHelper(context) }

    val appPreferences: AppPreferences by lazy { AppPreferences(context) }

    val repoStore: RepoStore by lazy { RepoStore(context) }

    val sshKeyStore: SshKeyStore by lazy { SshKeyStore(context) }

    val repoManager: RepoManager by lazy {
        RepoManager(
            RepoEnvironment(
                context = context,
                store = repoStore,
                keyStore = sshKeyStore,
                uiHelper = uiHelper,
                appScope = appScope,
                awaitOnline = networkMonitor::awaitOnline,
            ),
            appPreferences,
        )
    }

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(context) }

    /** Waits here until there is a stream, also while the app is still being set up. */
    val shared = MutableStateFlow<Shared?>(null)

    val activeRepo: RepoSession get() = repoManager.active.value
}

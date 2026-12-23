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
import io.github.leonhardweiler.diffusion.manager.Recogniser
import io.github.leonhardweiler.diffusion.manager.RepoEnvironment
import io.github.leonhardweiler.diffusion.manager.RepoManager
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.manager.Reminded
import io.github.leonhardweiler.diffusion.manager.Reminders
import io.github.leonhardweiler.diffusion.manager.SpeechReader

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

    /** Waits here until the stream shows it. */
    val reminded = MutableStateFlow<Reminded?>(null)

    val reminders: Reminders by lazy { Reminders(context, repoManager, appPreferences) }

    val recogniser: Recogniser by lazy { Recogniser(repoManager, SpeechReader(context, networkMonitor)) }

    val activeRepo: RepoSession get() = repoManager.active.value
}

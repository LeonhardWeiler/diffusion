package io.github.leonhardweiler.diffusion.manager

import android.content.Context
import io.github.leonhardweiler.diffusion.data.repo.RepoStore
import io.github.leonhardweiler.diffusion.data.repo.SshKeyStore
import io.github.leonhardweiler.diffusion.helper.UiHelper
import kotlinx.coroutines.CoroutineScope

class RepoEnvironment(
    val context: Context,
    val store: RepoStore,
    val keyStore: SshKeyStore,
    val uiHelper: UiHelper,
    val appScope: CoroutineScope,
    val awaitOnline: suspend (wifiOnly: Boolean) -> Boolean,
)

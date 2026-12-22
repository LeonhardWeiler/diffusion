package io.github.leonhardweiler.diffusion.ui.screen.setup.remote

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.leonhardweiler.diffusion.ui.navigation.NavHost
import io.github.leonhardweiler.diffusion.ui.navigation.rememberBackstack
import io.github.leonhardweiler.diffusion.manager.git.generateSshKeys
import io.github.leonhardweiler.diffusion.ui.destination.RemoteDestination
import io.github.leonhardweiler.diffusion.ui.destination.RemoteDestination.EnterUrl
import io.github.leonhardweiler.diffusion.ui.destination.RemoteDestination.GenerateNewKeys
import io.github.leonhardweiler.diffusion.ui.destination.RemoteDestination.SelectGenerateNewSshKeys
import io.github.leonhardweiler.diffusion.ui.model.Cred
import io.github.leonhardweiler.diffusion.ui.model.StorageConfiguration
import io.github.leonhardweiler.diffusion.ui.screen.settings.LogsScreen
import io.github.leonhardweiler.diffusion.ui.utils.slide
import io.github.leonhardweiler.diffusion.ui.viewmodel.SetupViewModel

private const val TAG = "RemoteScreen"

@Composable
fun RemoteScreen(
    vm: SetupViewModel,
    storageConfig: StorageConfiguration,
    onInitSuccess: () -> Unit,
    onBackClick: () -> Unit,
    openedRemoteUrl: String? = null,
    alreadyOnDevice: Boolean = false,
) {
    val startDestination = when {
        openedRemoteUrl == null -> EnterUrl()
        isCloneUrlSupported(openedRemoteUrl) -> SelectGenerateNewSshKeys(url = openedRemoteUrl)
        else -> EnterUrl(defaultUrl = openedRemoteUrl)
    }

    val backstack = rememberBackstack(startDestination)

    fun back() {
        if (!backstack.pop()) onBackClick()
    }

    fun clone(url: String, cred: Cred) {
        vm.cloneRepo(
            storageConfig = storageConfig,
            remoteUrl = url,
            cred = cred,
            onSuccess = onInitSuccess
        )
        backstack.navigate(RemoteDestination.Cloning)
    }

    val initState = vm.initState.collectAsState().value
    val storedSshKeys = vm.storedSshKeys.collectAsState().value

    // outlives the steps below: the host may already know this key
    var newKey by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }

    NavHost(
        backstack = backstack,
        onBack = onBackClick,
        transition = { _, _, wentBack -> slide(backWard = wentBack) },
    ) { remoteDestination ->

        when (remoteDestination) {
            is EnterUrl -> EnterUrlScreen(
                onBackClick = { back() },
                defaultUrl = remoteDestination.defaultUrl,
                onUrl = { url -> backstack.navigate(SelectGenerateNewSshKeys(url = url)) }
            )

            is SelectGenerateNewSshKeys -> SelectGenerateNewSshKeysScreen(
                onBackClick = { back() },
                storedKeys = storedSshKeys,
                onUseStored = { key ->
                    backstack.navigate(
                        GenerateNewKeys(
                            url = remoteDestination.url,
                            storedKeyId = key.id
                        )
                    )
                },
                onGenerate = {
                    if (newKey == null) newKey = generateSshKeys()
                    backstack.navigate(
                        GenerateNewKeys(
                            url = remoteDestination.url
                        )
                    )
                },
                onCustom = {
                    backstack.navigate(
                        RemoteDestination.LoadKeysFromDevice(
                            url = remoteDestination.url
                        )
                    )
                }
            )

            is GenerateNewKeys -> GenerateNewSshKeysScreen(
                onBackClick = { backstack.pop() },
                cloneState = initState,
                remoteUrl = remoteDestination.url,
                alreadyOnDevice = alreadyOnDevice,
                key = when (val id = remoteDestination.storedKeyId) {
                    null -> newKey?.let { (public, private) -> Cred.Ssh(public, private, null) }
                    else -> storedSshKeys.firstOrNull { it.id == id }?.cred()
                },
                isStored = remoteDestination.storedKeyId != null,
                onRegenerate = { newKey = generateSshKeys() },
                cloneWith = { cred -> clone(remoteDestination.url, cred) },
            )

            is RemoteDestination.LoadKeysFromDevice -> LoadKeysFromDeviceScreen(
                onBackClick = { backstack.pop() },
                cloneState = initState,
                alreadyOnDevice = alreadyOnDevice,
                cloneWith = { cred -> clone(remoteDestination.url, cred) },
            )

            RemoteDestination.Cloning -> CloningScreen(
                cloneState = initState,
                onCancel = {
                    if (vm.cancelClone())
                        backstack.pop()
                },
                onShowLogs = {
                    backstack.navigate(RemoteDestination.Logs)
                }

            )

            RemoteDestination.Logs -> {
                LogsScreen(
                    onBackClick = {
                        backstack.pop()
                    },
                )
            }
        }
    }

    // below the NavHost: the back handler composed last wins
    BackHandler(enabled = initState.isLoading()) {
    }
}


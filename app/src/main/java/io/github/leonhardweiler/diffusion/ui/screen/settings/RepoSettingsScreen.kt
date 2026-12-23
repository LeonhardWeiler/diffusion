package io.github.leonhardweiler.diffusion.ui.screen.settings

import android.content.ClipData
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.helper.repoWebUrl
import io.github.leonhardweiler.diffusion.helper.sshKeyLabel
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.ui.component.ConfirmRow
import io.github.leonhardweiler.diffusion.ui.component.SettingsGroup
import io.github.leonhardweiler.diffusion.ui.component.SettingsPage
import io.github.leonhardweiler.diffusion.ui.component.SettingsRow
import io.github.leonhardweiler.diffusion.ui.component.TextRow
import io.github.leonhardweiler.diffusion.ui.component.ToggleRow
import io.github.leonhardweiler.diffusion.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

@Composable
fun RepoSettingsScreen(
    repo: RepoSession,
    onBackClick: () -> Unit,
    onRemoved: (wasShown: Boolean) -> Unit,
    vm: SettingsViewModel,
) {
    SettingsPage(title = repo.name, onBackClick = onBackClick) {
        SettingsGroup(stringResource(R.string.sync)) {
            val state by repo.storageManager.syncState.collectAsStateWithLifecycle()
            val hasLocalChanges by repo.storageManager.hasLocalChanges.collectAsStateWithLifecycle()
            SettingsRow(
                title = stringResource(R.string.sync_now),
                description = if (hasLocalChanges) {
                    stringResource(R.string.sync_not_synced, state.message())
                } else {
                    state.message()
                },
                icon = Icons.Default.CloudSync,
                onClick = { vm.sync(repo) }.takeUnless { state.isLoading() },
            )

            val syncOnOpenAndClose by repo.prefs.syncOnOpenAndClose.getAsState()
            ToggleRow(
                title = stringResource(R.string.sync_automatically),
                description = stringResource(R.string.sync_automatically_subtitle),
                checked = syncOnOpenAndClose,
                onCheckedChange = { vm.update { repo.prefs.syncOnOpenAndClose.update(it) } },
            )

            if (syncOnOpenAndClose) {
                val syncOnlyOnWifi by repo.prefs.syncOnlyOnWifi.getAsState()
                ToggleRow(
                    title = stringResource(R.string.sync_only_on_wifi),
                    description = stringResource(R.string.sync_only_on_wifi_subtitle),
                    checked = syncOnlyOnWifi,
                    onCheckedChange = { vm.update { repo.prefs.syncOnlyOnWifi.update(it) } },
                )
            }
        }

        SettingsGroup(stringResource(R.string.remote)) {
            val remoteUrl by repo.prefs.remoteUrl.getAsState()
            TextRow(
                title = stringResource(R.string.remote_url),
                value = remoteUrl,
                keyboardType = KeyboardType.Uri,
                onSave = { vm.updateRemoteUrl(repo, it) },
            )

            repoWebUrl(remoteUrl)?.let { link ->
                val uriHandler = LocalUriHandler.current
                SettingsRow(
                    title = stringResource(R.string.open_in_browser),
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    onClick = {
                        try {
                            uriHandler.openUri(link)
                        } catch (_: IllegalArgumentException) {
                            vm.uiHelper.makeToast(vm.uiHelper.getString(R.string.error_no_app_for_link))
                        }
                    },
                )
            }

            val keyId by repo.prefs.sshKeyId.getAsState()
            val keys by vm.sshKeys.collectAsStateWithLifecycle(initialValue = emptyList())
            val clipboard = LocalClipboard.current
            val scope = rememberCoroutineScope()

            keys.firstOrNull { it.id == keyId }?.publicKey?.let { publicKey ->
                SettingsRow(
                    title = stringResource(R.string.copy_public_key),
                    description = sshKeyLabel(publicKey),
                    icon = Icons.Default.ContentCopy,
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, publicKey)))
                            vm.uiHelper.makeToast(vm.uiHelper.getString(R.string.key_copied))
                        }
                    },
                )
            }

            ConfirmRow(
                title = stringResource(R.string.new_key),
                description = stringResource(R.string.new_key_subtitle),
                icon = Icons.Default.Autorenew,
                question = stringResource(R.string.regenerate_key_confirmation),
                onConfirm = { vm.regenerateSshKey(repo) },
            )
        }

        SettingsGroup(stringResource(R.string.git_author)) {
            val authorName by repo.prefs.authorName.getAsState()
            TextRow(
                title = stringResource(R.string.name),
                value = authorName,
                onSave = { vm.update { repo.prefs.authorName.update(it) } },
            )

            val authorEmail by repo.prefs.authorEmail.getAsState()
            TextRow(
                title = stringResource(R.string.email),
                value = authorEmail,
                keyboardType = KeyboardType.Email,
                onSave = { vm.update { repo.prefs.authorEmail.update(it) } },
            )
        }

        SettingsGroup(stringResource(R.string.on_this_device)) {
            SettingsRow(
                title = stringResource(R.string.repository_folder),
                description = repo.path,
                icon = Icons.Default.Folder,
            )

            if (repo.id == vm.activeRepo.id) {
                SettingsRow(
                    title = stringResource(R.string.reload_notes),
                    icon = Icons.Default.Refresh,
                    onClick = vm::reloadIndex,
                )
            }

            ConfirmRow(
                title = stringResource(R.string.close_repository),
                description = stringResource(R.string.close_repository_subtitle),
                icon = Icons.AutoMirrored.Filled.Logout,
                question = stringResource(R.string.close_repository_confirmation),
                onConfirm = { vm.removeRepo(repo, onRemoved) },
            )
        }
    }
}

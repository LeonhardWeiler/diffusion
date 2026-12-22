package io.github.leonhardweiler.diffusion.ui.screen.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.ui.component.AppPage
import io.github.leonhardweiler.diffusion.ui.component.DefaultSettingsRow
import io.github.leonhardweiler.diffusion.ui.component.RequestConfirmationDialog
import io.github.leonhardweiler.diffusion.ui.component.SettingsSection
import io.github.leonhardweiler.diffusion.ui.component.StringSettings
import io.github.leonhardweiler.diffusion.ui.component.ToggleableSettings
import io.github.leonhardweiler.diffusion.ui.viewmodel.SettingsViewModel

@Composable
fun RepoSettingsScreen(
    repo: RepoSession,
    onBackClick: () -> Unit,
    onRemoved: (wasShown: Boolean) -> Unit,
    vm: SettingsViewModel,
) {
    AppPage(
        title = repo.name,
        onBackClick = onBackClick,
    ) {
        SettingsSection(
            title = stringResource(R.string.repository),
            isLast = true,
        ) {
            val authorName by repo.prefs.authorName.getAsState()
            StringSettings(
                title = stringResource(R.string.git_author_name),
                subtitle = authorName.ifEmpty { stringResource(id = R.string.none) },
                stringValue = authorName,
                onChange = { updated ->
                    vm.update { repo.prefs.authorName.update(updated.trim()) }
                }
            )

            val authorEmail by repo.prefs.authorEmail.getAsState()
            StringSettings(
                title = stringResource(R.string.git_author_email),
                subtitle = authorEmail.ifEmpty { stringResource(id = R.string.none) },
                stringValue = authorEmail,
                onChange = { updated ->
                    vm.update { repo.prefs.authorEmail.update(updated.trim()) }
                },
                keyboardType = KeyboardType.Email
            )

            val remoteUrl by repo.prefs.remoteUrl.getAsState()

            SshKeyRow(repo = repo, remoteUrl = remoteUrl, vm = vm)

            StringSettings(
                title = stringResource(R.string.remote_url),
                subtitle = remoteUrl.ifEmpty { stringResource(id = R.string.none) },
                stringValue = remoteUrl,
                onChange = { vm.updateRemoteUrl(repo, it) },
                endContent = { OpenRepositoryButton(remoteUrl = remoteUrl, vm = vm) },
                showFullText = false,
                keyboardType = KeyboardType.Uri
            )

            DefaultSettingsRow(
                title = stringResource(R.string.repository_folder),
                subTitle = repo.path,
                startIcon = Icons.Default.Folder,
            )

            val syncOnOpenAndClose by repo.prefs.syncOnOpenAndClose.getAsState()
            ToggleableSettings(
                title = stringResource(R.string.sync_automatically),
                subtitle = stringResource(R.string.sync_automatically_subtitle),
                checked = syncOnOpenAndClose,
                onCheckedChange = {
                    vm.update { repo.prefs.syncOnOpenAndClose.update(it) }
                }
            )

            if (syncOnOpenAndClose) {
                val syncOnlyOnWifi by repo.prefs.syncOnlyOnWifi.getAsState()
                ToggleableSettings(
                    title = stringResource(R.string.sync_only_on_wifi),
                    subtitle = stringResource(R.string.sync_only_on_wifi_subtitle),
                    checked = syncOnlyOnWifi,
                    onCheckedChange = {
                        vm.update { repo.prefs.syncOnlyOnWifi.update(it) }
                    }
                )
            }

            val expanded = rememberSaveable { mutableStateOf(false) }

            DefaultSettingsRow(
                title = stringResource(R.string.close_repository),
                subTitle = stringResource(R.string.close_repository_subtitle),
                startIcon = Icons.AutoMirrored.Filled.Logout,
                onClick = { expanded.value = true }
            )

            RequestConfirmationDialog(
                expanded = expanded,
                text = stringResource(R.string.close_repository_confirmation),
                onConfirmation = { vm.removeRepo(repo, onRemoved) }
            )
        }
    }
}

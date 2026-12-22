package io.github.leonhardweiler.diffusion.ui.screen.settings

import android.content.ClipData
import android.content.ClipDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.helper.repoWebUrl
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.ui.component.DefaultSettingsRow
import io.github.leonhardweiler.diffusion.ui.component.RequestConfirmationDialog
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

@Composable
internal fun SshKeyRow(
    repo: RepoSession,
    remoteUrl: String,
    vm: SettingsViewModel,
) {
    val keyId by repo.prefs.sshKeyId.getAsState()
    val keys by vm.sshKeys.collectAsStateWithLifecycle(initialValue = emptyList())

    val publicKey = keys.firstOrNull { it.id == keyId }?.publicKey.orEmpty()

    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current

    val regenerating = rememberSaveable { mutableStateOf(false) }

    DefaultSettingsRow(
        title = stringResource(R.string.ssh_key),
        subTitle = publicKey.ifEmpty { stringResource(R.string.none) },
        showFullText = false,
        endContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    enabled = publicKey.isNotEmpty(),
                    onClick = {
                        val data = ClipData(
                            ClipDescription(
                                "public ssh key",
                                arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)
                            ),
                            ClipData.Item(publicKey)
                        )

                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(data))
                            vm.uiHelper.makeToast(vm.uiHelper.getString(R.string.key_copied))
                        }
                    }
                ) {
                    SimpleIcon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.copy_key)
                    )
                }

                Button(onClick = { regenerating.value = true }) {
                    SimpleIcon(
                        imageVector = Icons.Default.Autorenew,
                        contentDescription = stringResource(R.string.regenerate_key)
                    )
                }

                OpenRepositoryButton(remoteUrl = remoteUrl, vm = vm)
            }
        },
    )

    RequestConfirmationDialog(
        expanded = regenerating,
        text = stringResource(R.string.regenerate_key_confirmation),
        onConfirmation = { vm.regenerateSshKey(repo) }
    )
}

@Composable
internal fun OpenRepositoryButton(remoteUrl: String, vm: SettingsViewModel) {
    val uriHandler = LocalUriHandler.current

    Button(
        onClick = {
            val link = repoWebUrl(remoteUrl)
            if (link == null) {
                vm.uiHelper.makeToast(vm.uiHelper.getString(R.string.error_invalid_link))
                return@Button
            }
            try {
                uriHandler.openUri(link)
            } catch (_: Exception) {
                vm.uiHelper.makeToast(vm.uiHelper.getString(R.string.error_invalid_link))
            }
        }
    ) {
        SimpleIcon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = stringResource(R.string.open_in_browser)
        )
    }
}

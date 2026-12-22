package io.github.leonhardweiler.diffusion.ui.screen.setup.remote

import android.content.ClipData
import android.content.ClipDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.ui.component.AppPage
import io.github.leonhardweiler.diffusion.ui.component.SetupButton
import io.github.leonhardweiler.diffusion.ui.component.SetupLine
import io.github.leonhardweiler.diffusion.ui.component.SetupPage
import io.github.leonhardweiler.diffusion.ui.model.Cred
import io.github.leonhardweiler.diffusion.ui.viewmodel.InitState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val KEY_COPIED_LABEL_MS = 2_000L

@Composable
fun GenerateNewSshKeysScreen(
    onBackClick: () -> Unit,
    cloneState: InitState,
    remoteUrl: String,
    alreadyOnDevice: Boolean,
    key: Cred.Ssh?,
    isStored: Boolean,
    onRegenerate: () -> Unit,
    cloneWith: (Cred) -> Unit,
) {
    AppPage(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        onBackClick = onBackClick,
        onBackClickEnabled = !cloneState.isLoading()
    ) {
        val scope = rememberCoroutineScope()

        val publicKey = key?.publicKey.orEmpty()

        val keyCopied = rememberSaveable { mutableStateOf(isStored) }

        val justCopied = remember { mutableStateOf(false) }

        val copyCount = remember { mutableIntStateOf(0) }

        LaunchedEffect(copyCount.intValue) {
            if (copyCount.intValue == 0) return@LaunchedEffect
            justCopied.value = true
            delay(KEY_COPIED_LABEL_MS)
            justCopied.value = false
        }

        val clipboard = LocalClipboard.current

        fun copyKey() {
            val data = ClipData(
                ClipDescription("public ssh key", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),
                ClipData.Item(publicKey)
            )

            scope.launch {
                clipboard.setClipEntry(ClipEntry(data))
                keyCopied.value = true
                copyCount.intValue++
            }
        }

        SetupPage(
            title = stringResource(
                if (!isStored) {
                    R.string.ssh_keys_setup_title
                } else {
                    R.string.ssh_keys_stored_title
                }
            )
        ) {
            SetupLine(
                text = "1. " + stringResource(
                    if (!isStored) R.string.copy_the_key else R.string.add_key_if_missing
                )
            ) {
                KeyBox(publicKey = publicKey)
                CopyKeyButton(justCopied = justCopied, onCopy = ::copyKey)

                if (!isStored) {
                    SetupButton(
                        text = stringResource(R.string.regenerate_key),
                        onClick = {
                            onRegenerate()
                            keyCopied.value = false
                            justCopied.value = false
                            copyCount.intValue = 0
                        }
                    )
                } else {
                    OpenRepositoryButton(remoteUrl = remoteUrl)
                }
            }

            if (!isStored) {
                SetupLine(text = "2. " + stringResource(R.string.paste_deploy_key_no_provider)) {
                    OpenRepositoryButton(remoteUrl = remoteUrl)
                }
            }

            SetupLine(
                text = (if (!isStored) "3. " else "2. ") + stringResource(
                    if (alreadyOnDevice) R.string.try_syncing else R.string.try_cloning
                )
            ) {
                if (!isStored) {
                    Text(
                        modifier = Modifier.padding(bottom = 8.dp),
                        text = stringResource(R.string.copy_key_first),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                StartButton(
                    alreadyOnDevice = alreadyOnDevice,
                    enabled = keyCopied.value && key != null,
                    onClick = { key?.let(cloneWith) },
                )
            }
        }
    }
}

@Preview
@Composable
private fun GenerateNewSshKeysScreenPreview() {
    GenerateNewSshKeysScreen(
        onBackClick = {},
        cloneState = InitState.Idle,
        remoteUrl = "git@github.com:LeonhardWeiler/diffusion.git",
        alreadyOnDevice = false,
        key = Cred.Ssh(
            publicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIexample",
            privateKey = "",
            passphrase = null,
        ),
        isStored = false,
        onRegenerate = {},
        cloneWith = {},
    )
}

@Preview
@Composable
private fun StoredSshKeyScreenPreview() {
    GenerateNewSshKeysScreen(
        onBackClick = {},
        cloneState = InitState.Idle,
        remoteUrl = "git@github.com:LeonhardWeiler/diffusion.git",
        alreadyOnDevice = true,
        key = Cred.Ssh(
            publicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIexample",
            privateKey = "",
            passphrase = null,
        ),
        isStored = true,
        onRegenerate = {},
        cloneWith = {},
    )
}

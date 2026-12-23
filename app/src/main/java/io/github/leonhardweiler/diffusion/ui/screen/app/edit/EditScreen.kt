package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import io.github.leonhardweiler.diffusion.ui.screen.app.stream.rememberEntryFormats
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.EntryFormats
import io.github.leonhardweiler.diffusion.data.index.writtenIn
import io.github.leonhardweiler.diffusion.data.index.fileTitle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.RefOffers
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.MarkDownVM
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.textViewModel

private fun titleOf(fileName: String, formats: EntryFormats): String =
    fileTitle(fileName).takeIf { it != fileName } ?: writtenIn(fileName)?.let(formats::moment) ?: fileName

@Composable
fun EditScreen(
    relativePath: String,
    onFinished: () -> Unit,
    onOpen: (Entry) -> Unit,
) {
    textViewModel(relativePath, onMissing = onFinished)?.let { Editor(it, onFinished, onOpen) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Editor(
    vm: TextVM,
    onFinished: () -> Unit,
    onOpen: (Entry) -> Unit,
) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.saveNow()
    }

    fun finish() {
        vm.saveNow()
        onFinished()
    }

    BackHandler {
        finish()
    }

    val readScrollState = rememberLazyListState()
    val writeScrollState = rememberScrollState()

    val hasReadingMode = vm is MarkDownVM

    val isReadOnlyModeActive = hasReadingMode && vm.isReading.value

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            val backgroundColor = MaterialTheme.colorScheme.surfaceColorAtElevation(15.dp)

            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = backgroundColor
                ),
                navigationIcon = {
                    IconButton(
                        onClick = { finish() },
                    ) {
                        SimpleIcon(
                            imageVector = Icons.AutoMirrored.Default.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                title = {
                    Text(
                        modifier = Modifier.fillMaxWidth(),
                        text = titleOf(vm.fileName, rememberEntryFormats()),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    if (!hasReadingMode) return@TopAppBar

                    IconButton(
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        onClick = {
                            vm.setReadOnlyMode(!isReadOnlyModeActive)
                        },
                    ) {
                        SimpleIcon(
                            imageVector = if (isReadOnlyModeActive) {
                                Icons.Default.Edit
                            } else {
                                Icons.Default.Visibility
                            },
                            contentDescription = if (isReadOnlyModeActive) {
                                stringResource(R.string.edit_note)
                            } else {
                                stringResource(R.string.view_note)
                            }
                        )
                    }
                }
            )
        }
    ) { paddingValues ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                when (vm) {
                    is MarkDownVM -> {
                        MarkDownContent(
                            vm = vm,
                            isReadOnlyModeActive = isReadOnlyModeActive,
                            readScrollState = readScrollState,
                            writeScrollState = writeScrollState,
                            onOpen = { entry ->
                                vm.saveNow()
                                onOpen(entry)
                            },
                        )
                    }

                    else -> {
                        GenericTextField(
                            vm = vm,
                            scrollState = writeScrollState,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            if (!isReadOnlyModeActive) RefOffers(vm.content, vm.entries.collectAsState().value, vm.fileName)
        }
    }
}

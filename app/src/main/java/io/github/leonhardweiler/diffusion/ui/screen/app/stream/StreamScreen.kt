package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.helper.openFileWithAnotherApp
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.screen.app.grid.SyncButton
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import kotlinx.coroutines.launch

@Composable
fun StreamScreen(
    onSettingsClick: () -> Unit,
    onBrowseClick: () -> Unit,
    onEditClick: (relativePath: String) -> Unit,
) {
    val vm: StreamViewModel = viewModel()
    val context = LocalContext.current

    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var tagging by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = tagging != null) { tagging = null }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.saveDraft()
    }

    Box {
        Scaffold(
            modifier = if (opened == null) Modifier else Modifier.clearAndSetSemantics { },
            topBar = { StreamTopBar(vm, onSettingsClick, onBrowseClick) },
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
            ) {
                val listState = rememberLazyListState()
                val scope = rememberCoroutineScope()

                EntryList(
                    vm = vm,
                    listState = listState,
                    onEntryClick = { entry ->
                        tagging = null
                        if (entry.isNote) opened = entry.relativePath
                        else openFileWithAnotherApp(context, vm.absolutePath(entry))
                    },
                    tagging = tagging,
                    onTag = { path -> tagging = path.takeIf { it != tagging } },
                    modifier = Modifier.weight(1f),
                )

                UndoBar(vm)
                TagSuggestions(vm.draft, vm.tags.collectAsState().value)

                MessageInput(
                    draft = vm.draft,
                    onFocus = { tagging = null },
                    onSend = {
                        scope.launch { listState.scrollToItem(0) }
                        vm.send()
                    },
                    onExpand = { vm.send(onSent = onEditClick) },
                )
            }
        }

        opened?.let { path ->
            ReadingCard(
                relativePath = path,
                vm = vm,
                onMoved = { opened = it },
                onClose = { opened = null },
                onExpand = {
                    opened = null
                    onEditClick(path)
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamTopBar(
    vm: StreamViewModel,
    onSettingsClick: () -> Unit,
    onBrowseClick: () -> Unit,
) {
    TopAppBar(
        title = {
            Text(text = vm.repoName, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        actions = {
            SyncButton(
                state = vm.syncState.collectAsState().value,
                hasLocalChanges = vm.hasLocalChanges.collectAsState().value,
                onClick = vm::syncWithRemote,
            )
            IconButton(onClick = onBrowseClick) {
                SimpleIcon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = stringResource(R.string.browse_files),
                )
            }
            IconButton(onClick = onSettingsClick) {
                SimpleIcon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.settings),
                )
            }
        },
    )
}

@Composable
private fun UndoBar(vm: StreamViewModel) {
    val done = vm.undo.value ?: return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 28.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            modifier = Modifier.weight(1f),
            text = done.tag?.let { stringResource(R.string.tagged_with, it) }
                ?: stringResource(R.string.tag_removed),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = vm::undoRetag) { Text(stringResource(R.string.undo)) }
    }
}

@Composable
private fun EntryList(
    vm: StreamViewModel,
    listState: LazyListState,
    onEntryClick: (Entry) -> Unit,
    tagging: String?,
    onTag: (relativePath: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // read here, not in the list: SideEffect has to run for every new row
    val rows = vm.rows.collectAsState().value
    val formats = rememberEntryFormats()

    // the list holds on to the row it shows, so a new one would arrive out of sight
    SideEffect {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(0)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        reverseLayout = true,
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        items(
            items = rows,
            key = { row ->
                when (row) {
                    is StreamRow.Message -> row.entry.relativePath
                    is StreamRow.Day -> row.day.toEpochDay()
                }
            },
            contentType = { row -> row::class },
        ) { row ->
            when (row) {
                is StreamRow.Message -> Column {
                    val path = row.entry.relativePath

                    EntryRow(
                        entry = row.entry,
                        formats = formats,
                        onClick = { onEntryClick(row.entry) },
                        onTag = { onTag(path) },
                    )

                    if (tagging == path) {
                        fun move(moves: Map<String, String>) {
                            onTag(null)
                            vm.startRetag(moves)
                        }

                        TagPicker(
                            modifier = Modifier.padding(bottom = 16.dp),
                            current = row.entry.tag,
                            tags = vm.tags.collectAsState().value,
                            onPick = { move(vm.retagging(path, it)) },
                            onRename = { tag, newTag -> move(vm.renaming(tag, newTag)) },
                        )
                    }
                }
                is StreamRow.Day -> DayHeading(row.day, formats)
            }
        }
    }
}

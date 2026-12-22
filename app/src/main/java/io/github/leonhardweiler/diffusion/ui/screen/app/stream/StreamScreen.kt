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
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.wordsIn
import io.github.leonhardweiler.diffusion.helper.openFileWithAnotherApp
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.screen.app.grid.SyncButton
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import kotlinx.coroutines.launch
import java.io.Serializable

/** What is being picked for an entry. */
internal data class Picking(val relativePath: String, val what: Picker) : Serializable

internal enum class Picker { Tag, Due }

@Composable
fun StreamScreen(
    onSettingsClick: () -> Unit,
    onBrowseClick: () -> Unit,
    onEditClick: (relativePath: String) -> Unit,
) {
    val vm = viewModel<StreamViewModel>().let { rememberSaveable(it, saver = it.searchSaver) { it } }
    val context = LocalContext.current

    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    var onlyTasks by rememberSaveable { mutableStateOf(false) }

    val isSearching by vm.isSearching

    BackHandler(enabled = onlyTasks || isSearching || picking != null) {
        when {
            picking != null -> picking = null
            isSearching -> vm.closeSearch()
            else -> onlyTasks = false
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.saveDraft()
    }

    val formats = rememberEntryFormats()

    Box {
        Scaffold(
            modifier = if (opened == null) Modifier else Modifier.clearAndSetSemantics { },
            topBar = {
                if (isSearching) SearchTopBar(
                    vm = vm,
                    formats = formats,
                    onClose = {
                        picking = null
                        vm.closeSearch()
                    },
                ) else StreamTopBar(
                    vm = vm,
                    onSearchClick = {
                        picking = null
                        vm.openSearch()
                    },
                    onSettingsClick = onSettingsClick,
                    onBrowseClick = onBrowseClick,
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
            ) {
                val streamState = rememberLazyListState()
                val tasksState = rememberLazyListState()
                val openTasks by vm.openTasks.collectAsState()
                val scope = rememberCoroutineScope()

                val words by remember { derivedStateOf { wordsIn(vm.query.text) } }
                val filters by vm.filters
                val isNarrowed = isSearching && (words.isNotEmpty() || filters.isNotEmpty())
                val results = if (isSearching) vm.results.collectAsState().value else null
                val resultsState = rememberSaveable(words, filters, saver = LazyListState.Saver) { LazyListState() }

                val listState = when {
                    isNarrowed -> resultsState
                    onlyTasks -> tasksState
                    else -> streamState
                }

                if (isNarrowed && results?.isDone == true && results.rows.isEmpty()) NothingFound(Modifier.weight(1f))
                else EntryList(
                    vm = vm,
                    rows = when {
                        isNarrowed -> results?.rows.orEmpty()
                        onlyTasks -> openTasks
                        else -> vm.rows.collectAsState().value
                    },
                    listState = listState,
                    formats = formats,
                    words = words,
                    onEntryClick = { entry ->
                        picking = null
                        if (entry.isNote) opened = entry.relativePath
                        else openFileWithAnotherApp(context, vm.absolutePath(entry))
                    },
                    picking = picking,
                    onPicking = { new -> picking = new.takeIf { it != picking } },
                    modifier = Modifier.weight(1f),
                )

                UndoBar(vm)

                if (isSearching) {
                    FilterOffers(vm, results, formats)
                    return@Column
                }

                TagSuggestions(vm.draft, vm.tags.collectAsState().value)

                if (!onlyTasks) DraftDueOffer(vm, formats)

                val isWriting by remember { derivedStateOf { vm.draft.text.isNotBlank() } }
                if (!isWriting) OpenTasksButton(openTasks, onlyTasks) {
                    picking = null
                    onlyTasks = it
                }

                MessageInput(
                    draft = vm.draft,
                    placeholder = if (onlyTasks) R.string.new_task else R.string.write_something,
                    onFocus = { picking = null },
                    onSend = {
                        scope.launch { listState.scrollToItem(0) }
                        vm.send(asTask = onlyTasks)
                    },
                    onExpand = { vm.send(asTask = onlyTasks, onSent = onEditClick) },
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
    onSearchClick: () -> Unit,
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
            IconButton(onClick = onSearchClick) {
                SimpleIcon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.search),
                )
            }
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
            text = done.tag?.let { stringResource(done.text, it) } ?: stringResource(done.text),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = vm::undoLast) { Text(stringResource(R.string.undo)) }
    }
}

@Composable
private fun DraftDueOffer(vm: StreamViewModel, formats: EntryFormats) {
    val due by remember(vm, formats) { derivedStateOf { dueIn(vm.draft.text, formats.now) } }

    due?.let { DueOffer(it, formats, isAccepted = vm.isTask.value) { accepted -> vm.isTask.value = accepted } }
}

@Composable
private fun EntryList(
    vm: StreamViewModel,
    rows: List<StreamRow>,
    listState: LazyListState,
    formats: EntryFormats,
    words: List<String>,
    onEntryClick: (Entry) -> Unit,
    picking: Picking?,
    onPicking: (Picking?) -> Unit,
    modifier: Modifier = Modifier,
) {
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
                        words = words,
                        onClick = { onEntryClick(row.entry) },
                        onTag = { onPicking(Picking(path, Picker.Tag)) },
                        onDue = { onPicking(Picking(path, Picker.Due)) },
                        onTask = { task ->
                            onPicking(null)
                            vm.startTask(path, row.entry.task, task)
                        },
                    )

                    when (picking) {
                        Picking(path, Picker.Tag) -> {
                            fun move(moves: Map<String, String>) {
                                onPicking(null)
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

                        Picking(path, Picker.Due) -> row.entry.task?.let { task ->
                            DuePicker(
                                modifier = Modifier.padding(bottom = 16.dp),
                                due = task.due,
                                onPick = { due ->
                                    onPicking(null)
                                    vm.startTask(path, task, task.copy(due = due))
                                },
                            )
                        }
                    }
                }
                is StreamRow.Day -> DayHeading(row.day, formats)
            }
        }
    }
}

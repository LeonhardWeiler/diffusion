package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.isRecording
import io.github.leonhardweiler.diffusion.data.index.linkedTo
import io.github.leonhardweiler.diffusion.data.index.messageNamed
import io.github.leonhardweiler.diffusion.data.index.wordsIn
import io.github.leonhardweiler.diffusion.helper.openFileWithAnotherApp
import io.github.leonhardweiler.diffusion.helper.shareWithAnotherApp
import io.github.leonhardweiler.diffusion.helper.uriOf
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.screen.app.grid.SyncButton
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.io.Serializable
import kotlin.random.Random

/** What is being picked for an entry. */
internal data class Picking(val relativePath: String, val what: Picker) : Serializable

internal enum class Picker { Tag, Due }

private val TagOfSelection = Picking("", Picker.Tag)

/** Where a tap on a link led to. */
private sealed interface Place : Serializable {
    val fileName: String

    /** The whole stream, at this entry. */
    data class At(override val fileName: String) : Place

    /** Only this entry and what is linked to it. */
    data class LinkedTo(override val fileName: String) : Place
}

private val process = Random.nextLong()

/** Ends with the process: the next one reads the entries in parts, and a position in the first part is another entry. */
private val PositionSaver = listSaver<LazyListState, Long>(
    save = { listOf(process, it.firstVisibleItemIndex.toLong(), it.firstVisibleItemScrollOffset.toLong()) },
    restore = { (savedBy, index, offset) ->
        if (savedBy == process) LazyListState(index.toInt(), offset.toInt()) else null
    },
)

private const val GLOW_MS = 1_500
private val NoGlow = { 0f }

@Composable
fun StreamScreen(
    onSettingsClick: () -> Unit,
    onBrowseClick: () -> Unit,
    onEditClick: (relativePath: String) -> Unit,
) {
    val vm = viewModel<StreamViewModel>().let { rememberSaveable(it, saver = it.searchSaver) { it } }
    val context = LocalContext.current
    val clipboard = LocalClipboard.current

    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    var onlyTasks by rememberSaveable { mutableStateOf(false) }

    var selected by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val entries by vm.entries.collectAsState()
    val selection by remember {
        derivedStateOf {
            if (selected.isEmpty()) emptyList() else entries.filter { it.relativePath in selected }.asReversed()
        }
    }

    // they lie on top of the search and the tasks, the last one is shown
    var places by rememberSaveable { mutableStateOf(emptyList<Place>()) }
    val place = places.lastOrNull()

    val isSearchOpen by vm.isSearching
    val isSearching = isSearchOpen && place == null
    val isInTasks = onlyTasks && place == null

    fun show(new: Place) {
        picking = null
        opened = null
        places += new
    }

    fun leavePlace() {
        picking = null
        places = places.dropLast(1)
    }

    fun leaveSelection() {
        picking = null
        selected = emptySet()
    }

    /** A place of an entry that is gone would stay empty. */
    fun leavePlacesOf(gone: List<Entry>) {
        places = places.filter { place -> gone.none { it.fileName == place.fileName } }
    }

    fun delete(gone: List<Entry>) {
        leaveSelection()
        leavePlacesOf(gone)
        vm.startDelete(gone.map { it.relativePath })
    }

    BackHandler(enabled = selection.isNotEmpty() || onlyTasks || isSearching || picking != null || place != null) {
        when {
            picking != null -> picking = null
            selection.isNotEmpty() -> leaveSelection()
            place != null -> leavePlace()
            isSearching -> vm.closeSearch()
            else -> onlyTasks = false
        }
    }

    var wantsFocus by remember { mutableStateOf(false) }
    val shared by MyApp.appModule.shared.collectAsState()
    val isDraftLoaded by vm.isDraftLoaded

    LaunchedEffect(shared, isDraftLoaded) {
        if (!isDraftLoaded) return@LaunchedEffect
        val taken = MyApp.appModule.shared.getAndUpdate { null } ?: return@LaunchedEffect

        opened = null
        onlyTasks = false
        places = emptyList()
        leaveSelection()
        vm.closeSearch()
        vm.take(taken)
        wantsFocus = true
    }

    val reminded by MyApp.appModule.reminded.collectAsState()

    LaunchedEffect(reminded) {
        val (repoId, fileName) = reminded ?: return@LaunchedEffect
        if (repoId != MyApp.appModule.activeRepo.id) return@LaunchedEffect
        MyApp.appModule.reminded.value = null

        leaveSelection()
        show(Place.At(fileName))
    }

    AskForNotifications(vm)

    // up here, so that what comes back always finds them
    val gallery = rememberLauncherForActivityResult(PickMultipleVisualMedia(), vm::attach)
    val camera = rememberLauncherForActivityResult(TakePicture()) { vm.attachTaken() }
    val microphone = rememberLauncherForActivityResult(RequestPermission()) { isAllowed ->
        val ui = MyApp.appModule.uiHelper
        if (isAllowed) vm.startRecording() else ui.makeToast(ui.getString(R.string.error_no_microphone))
    }

    fun openFile(file: Entry) = openFileWithAnotherApp(context, vm.absolutePath(file))

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.saveDraft()
    }

    val activity = LocalActivity.current
    fun leave() {
        if (activity?.isChangingConfigurations != true) vm.silence()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { leave() }
    DisposableEffect(vm) { onDispose { leave() } }

    val formats = rememberEntryFormats()

    Box {
        Scaffold(
            modifier = if (opened == null) Modifier else Modifier.clearAndSetSemantics { },
            topBar = {
                if (selection.isNotEmpty()) SelectionTopBar(selection.size, ::leaveSelection)
                else if (place is Place.LinkedTo) LinkedTopBar(::leavePlace)
                else if (isSearching) SearchTopBar(
                    vm = vm,
                    formats = formats,
                    onClose = {
                        picking = null
                        vm.closeSearch()
                    },
                ) else StreamTopBar(
                    vm = vm,
                    onBack = if (place == null) null else ::leavePlace,
                    onSearchClick = {
                        picking = null
                        places = emptyList()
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
                val streamState = rememberSaveable(saver = PositionSaver) { LazyListState() }
                val tasksState = rememberSaveable(saver = PositionSaver) { LazyListState() }
                val openTasks by vm.openTasks.collectAsState()
                val allRows by vm.rows.collectAsState()
                val linkedRows = remember(allRows, place) {
                    if (place is Place.LinkedTo) allRows.linkedTo(place.fileName) else emptyList()
                }

                val placeState = rememberSaveable(places, saver = PositionSaver) { LazyListState() }
                val glow = rememberArrival(places, allRows, placeState)
                val scope = rememberCoroutineScope()

                val words by remember { derivedStateOf { wordsIn(vm.query.text) } }
                val filters by vm.filters
                val isNarrowed = isSearching && (words.isNotEmpty() || filters.isNotEmpty())
                val results = if (isSearching) vm.results.collectAsState().value else null
                val resultsState = rememberSaveable(words, filters, saver = PositionSaver) { LazyListState() }

                val listState = when {
                    place != null -> placeState
                    isNarrowed -> resultsState
                    onlyTasks -> tasksState
                    else -> streamState
                }

                if (isNarrowed && results?.isDone == true && results.rows.isEmpty()) NothingFound(Modifier.weight(1f))
                else EntryList(
                    vm = vm,
                    rows = when {
                        place is Place.LinkedTo -> linkedRows
                        place != null -> allRows
                        isNarrowed -> results?.rows.orEmpty()
                        onlyTasks -> openTasks
                        else -> allRows
                    },
                    listState = listState,
                    formats = formats,
                    words = words,
                    onEntryClick = { entry ->
                        picking = null
                        if (entry.isNote) opened = entry.relativePath
                        else if (isRecording(entry.fileName)) vm.player.toggle(vm.absolutePath(entry))
                        else openFile(entry)
                    },
                    picking = picking,
                    onPicking = { new -> picking = new.takeIf { it != picking } },
                    selected = selected,
                    isSelecting = selection.isNotEmpty(),
                    onSelect = { entry ->
                        if (selection.isEmpty()) picking = null
                        val path = entry.relativePath
                        selected = if (path in selected) selected - path else selected + path
                    },
                    onDelete = { delete(listOf(it)) },
                    onReply = { entry ->
                        picking = null
                        vm.replyTo.value = entry.fileName
                        if (isSearching) vm.closeSearch()
                        wantsFocus = true
                    },
                    onGoTo = { show(Place.At(it)) },
                    onFile = ::openFile,
                    onLinked = { show(Place.LinkedTo(it.fileName)) },
                    glowing = (place as? Place.At)?.fileName,
                    glow = { glow.value },
                    modifier = Modifier.weight(1f),
                )

                UndoBar(vm)

                if (selection.isNotEmpty()) {
                    if (picking == TagOfSelection) {
                        fun move(moves: Map<String, String>) {
                            leaveSelection()
                            vm.startRetag(moves)
                        }

                        TagPicker(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            current = selection.map { it.tag }.distinct().singleOrNull(),
                            tags = vm.tags.collectAsState().value,
                            onPick = { tag -> move(vm.retagging(selection.map { it.relativePath }, tag)) },
                            onRename = { tag, newTag -> move(vm.renaming(tag, newTag)) },
                        )
                    }

                    SelectionBar(
                        entries = selection,
                        onMerge = {
                            val parts = selection
                            leaveSelection()
                            vm.startMerge(parts) { fileName ->
                                leavePlacesOf(parts)
                                show(Place.At(fileName))
                            }
                        },
                        onTag = { picking = if (picking == null) TagOfSelection else null },
                        onTask = {
                            vm.startToggleTasks(selection)
                            leaveSelection()
                        },
                        onCopy = {
                            val copied = selection
                            leaveSelection()
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, vm.textOf(copied))))
                            }
                        },
                        onShare = {
                            val shared = selection
                            leaveSelection()
                            scope.launch {
                                val (notes, files) = shared.partition { it.isNote }
                                val all = files + notes.flatMap { it.files }
                                shareWithAnotherApp(context, vm.textOf(notes), all.map(vm::absolutePath))
                            }
                        },
                        onDelete = { delete(selection) },
                    )
                    return@Column
                }

                if (isSearching) {
                    FilterOffers(vm, results, formats)
                    return@Column
                }

                TagSuggestions(vm.draft, vm.tags.collectAsState().value)
                RefOffers(vm.draft, entries, own = null)

                if (!isInTasks) DraftDueOffer(vm, formats)

                val isWriting by remember { derivedStateOf { vm.draft.text.isNotBlank() } }
                if (!isWriting && place !is Place.LinkedTo) OpenTasksButton(openTasks, isInTasks) {
                    picking = null
                    places = emptyList()
                    vm.closeSearch()
                    onlyTasks = it
                }

                val repliesTo = vm.replyTo.value?.let { name ->
                    remember(allRows, name) { allRows.messageNamed(name) }?.entry
                }
                repliesTo?.let {
                    QuoteBar(
                        of = it,
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp),
                        onClick = { show(Place.At(it.fileName)) },
                        onRemove = { vm.replyTo.value = null },
                    )
                }

                val attached by vm.attachments.files.collectAsState()
                if (attached.isNotEmpty()) HeldFiles(
                    player = vm.player,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp),
                    held = attached.map { file ->
                        HeldFile(
                            name = file.name,
                            path = file.name?.let(vm.attachments::pathOf).orEmpty(),
                            onRemove = {
                                vm.player.close()
                                vm.attachments.remove(file)
                            },
                        )
                    },
                )

                val recordingSince by vm.recorder.since.collectAsState()
                recordingSince?.let {
                    RunningRecording(it, Modifier.padding(start = 28.dp, top = 8.dp, end = 12.dp))
                }

                val linkedTo = (place as? Place.LinkedTo)?.fileName

                MessageInput(
                    draft = vm.draft,
                    entries = entries,
                    attached = attached,
                    onPick = { gallery.launch(PickVisualMediaRequest()) },
                    onTakePhoto = {
                        scope.launch {
                            val photo = uriOf(context, vm.newPhoto())
                            try {
                                camera.launch(photo)
                            } catch (_: ActivityNotFoundException) {
                                val ui = MyApp.appModule.uiHelper
                                ui.makeToast(ui.getString(R.string.error_no_camera))
                            }
                        }
                    },
                    isRecording = recordingSince != null,
                    onRecord = { microphone.launch(Manifest.permission.RECORD_AUDIO) },
                    onStopRecording = vm.recorder::startStop,
                    placeholder = when {
                        linkedTo != null -> R.string.write_to_it
                        isInTasks -> R.string.new_task
                        else -> R.string.write_something
                    },
                    wantsFocus = wantsFocus,
                    onFocus = {
                        picking = null
                        wantsFocus = false
                    },
                    onSend = {
                        vm.send(asTask = isInTasks, linkedTo)
                        if (place is Place.At) {
                            places = emptyList()
                            vm.closeSearch()
                            onlyTasks = false
                        }
                        scope.launch { (if (place is Place.At) streamState else listState).scrollToItem(0) }
                    },
                    onExpand = { vm.send(asTask = isInTasks, linkedTo, onSent = onEditClick) },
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
                onGoTo = { show(Place.At(it)) },
                onFile = ::openFile,
                onLinked = { show(Place.LinkedTo(it)) },
            )
        }
    }
}

/** Brings the entry that was gone to into sight once, and returns how much it still glows. */
@Composable
private fun rememberArrival(places: List<Place>, rows: List<StreamRow>, listState: LazyListState): Animatable<Float, *> {
    val glow = remember(places) { Animatable(0f) }
    var arrivedIn by rememberSaveable(places) { mutableStateOf<Long?>(null) }

    val index = remember(places, rows) {
        val target = places.lastOrNull() as? Place.At
        rows.indexOfFirst { it is StreamRow.Message && it.entry.fileName == target?.fileName }
    }

    LaunchedEffect(places, index != -1) {
        if (index == -1 || arrivedIn == process) return@LaunchedEffect

        val height = snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        listState.scrollToItem(index)
        val free = height - listState.layoutInfo.visibleItemsInfo.first { it.index == index }.size
        listState.scrollToItem(index, scrollOffset = -minOf(free / 2, free))
        arrivedIn = process

        glow.snapTo(1f)
        glow.animateTo(0f, tween(GLOW_MS))
    }
    return glow
}

/** Once, and not before there is something to remind of. */
@Composable
private fun AskForNotifications(vm: StreamViewModel) {
    val question = rememberLauncherForActivityResult(RequestPermission()) { }

    LaunchedEffect(vm) {
        if (!MyApp.appModule.reminders.wantToAsk()) return@LaunchedEffect

        vm.openTasks.first { tasks ->
            val now = LocalDateTime.now()
            tasks.any { it.entry.task?.due?.isOver(now) == false }
        }
        MyApp.appModule.appPreferences.askedForNotifications.update(true)
        @SuppressLint("InlinedApi")
        question.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        SimpleIcon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.back),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkedTopBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text(stringResource(R.string.linked)) },
        navigationIcon = { BackButton(onBack) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamTopBar(
    vm: StreamViewModel,
    onBack: (() -> Unit)?,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onBrowseClick: () -> Unit,
) {
    TopAppBar(
        title = {
            Text(text = vm.repoName, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = { onBack?.let { BackButton(it) } },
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
            text = done.detail?.let { stringResource(done.text, it) } ?: stringResource(done.text),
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
    selected: Set<String>,
    isSelecting: Boolean,
    onSelect: (Entry) -> Unit,
    onDelete: (Entry) -> Unit,
    onReply: (Entry) -> Unit,
    onGoTo: (fileName: String) -> Unit,
    onFile: (Entry) -> Unit,
    onLinked: (Entry) -> Unit,
    glowing: String?,
    glow: () -> Float,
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

                    Box {
                        Box(if (isSelecting) Modifier.clearAndSetSemantics { } else Modifier) {
                            EntryRow(
                                message = row,
                                formats = formats,
                                words = words,
                                onClick = { onEntryClick(row.entry) },
                                onSelect = { onSelect(row.entry) },
                                onReply = { onReply(row.entry) },
                                onTag = { onPicking(Picking(path, Picker.Tag)) },
                                onDelete = { onDelete(row.entry) },
                                onDue = { onPicking(Picking(path, Picker.Due)) },
                                onTask = { task ->
                                    onPicking(null)
                                    vm.startTask(path, row.entry.task, task)
                                },
                                onGoTo = onGoTo,
                                onFile = onFile,
                                pathOf = vm::absolutePath,
                                player = vm.player,
                                onLinked = { onLinked(row.entry) },
                                glow = if (row.entry.fileName == glowing) glow else NoGlow,
                            )
                        }
                        if (isSelecting) SelectionCover(
                            entry = row.entry,
                            isSelected = path in selected,
                            onChange = { onSelect(row.entry) },
                            modifier = Modifier.matchParentSize().padding(bottom = 8.dp),
                        )
                    }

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
                                onPick = { move(vm.retagging(listOf(path), it)) },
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

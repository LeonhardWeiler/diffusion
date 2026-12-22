package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.fileTitle
import io.github.leonhardweiler.diffusion.data.index.messageNamed
import io.github.leonhardweiler.diffusion.data.index.newDueIn
import io.github.leonhardweiler.diffusion.data.index.tagOf
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.GenericTextField
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.textViewModel
import kotlinx.coroutines.flow.drop

private const val DIM = 0.6f

private val FILES_HEIGHT = 168.dp

@Composable
internal fun ReadingCard(
    relativePath: String,
    vm: StreamViewModel,
    onMoved: (relativePath: String) -> Unit,
    onClose: () -> Unit,
    onExpand: () -> Unit,
    onGoTo: (fileName: String) -> Unit,
    onFile: (Entry) -> Unit,
    onLinked: (fileName: String) -> Unit,
) {
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }

    // a new tag moves the file, and the text stays open
    val openedAt = remember { relativePath }

    BackHandler { if (picker != null) picker = null else onClose() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = DIM))
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            .safeDrawingPadding()
            .padding(8.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides rememberViewModelStoreOwner()) {
            val textVM = textViewModel(openedAt, onMissing = onClose)
                ?: return@CompositionLocalProvider

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(20.dp),
                color = entryColor(tagOf(relativePath)),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                val formats = rememberEntryFormats()
                val task = textVM.task.value
                val rows by vm.rows.collectAsState()
                val message = remember(rows, relativePath) {
                    rows.messageNamed(relativePath.substringAfterLast("/"))
                }

                fun setTask(new: Task?) {
                    picker = null
                    textVM.setTask(new)
                    vm.taskChanged(relativePath, before = task, new)
                }

                Column {
                    CardBar(
                        relativePath = relativePath,
                        message = message,
                        formats = formats,
                        task = task,
                        onTask = ::setTask,
                        onPicker = { new -> picker = new.takeIf { it != picker } },
                        onClose = onClose,
                        onExpand = onExpand,
                        onLinked = { message?.let { onLinked(it.entry.fileName) } },
                    )

                    message?.repliesTo?.let { target ->
                        QuoteBar(
                            of = target,
                            modifier = Modifier.padding(start = 16.dp, end = 4.dp),
                            onClick = { onGoTo(target.fileName) },
                            onRemove = {
                                textVM.removeReply()
                                vm.replyRemoved(relativePath, before = target.fileName)
                            },
                        )
                    }

                    message?.entry?.files?.let { files ->
                        Column(
                            Modifier
                                .heightIn(max = FILES_HEIGHT)
                                .verticalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 4.dp),
                        ) {
                            files.forEach { file ->
                                FileBar(
                                    name = fileTitle(file.fileName),
                                    onRemove = { vm.fileDetached(relativePath, before = textVM.detach(file.fileName)) },
                                    onClick = { onFile(file) },
                                )
                            }
                        }
                    }

                    when (picker) {
                        Picker.Tag -> {
                            fun move(moves: Map<String, String>) {
                                picker = null
                                textVM.moveWith({ vm.retag(moves) }, onMoved)
                            }

                            TagPicker(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                current = tagOf(relativePath),
                                tags = vm.tags.collectAsState().value,
                                onPick = { move(vm.retagging(listOf(relativePath), it)) },
                                onRename = { tag, newTag -> move(vm.renaming(tag, newTag)) },
                            )
                        }

                        Picker.Due -> if (task != null) DuePicker(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            due = task.due,
                            onPick = { setTask(task.copy(due = it)) },
                        )

                        null -> {}
                    }

                    CardText(textVM, hasFocus = picker == null, onGoTo, Modifier.weight(1f, fill = false))

                    if (task == null) {
                        val due by remember(textVM, formats) {
                            derivedStateOf { newDueIn(textVM.openedText, textVM.content.text, formats.now) }
                        }
                        due?.let {
                            Box(modifier = Modifier.padding(start = 4.dp, bottom = 16.dp)) {
                                DueOffer(it, formats, isAccepted = false) { _ -> setTask(Task(due = it)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardBar(
    relativePath: String,
    message: StreamRow.Message?,
    formats: EntryFormats,
    task: Task?,
    onTask: (Task?) -> Unit,
    onPicker: (Picker) -> Unit,
    onClose: () -> Unit,
    onExpand: () -> Unit,
    onLinked: () -> Unit,
) {
    val date = message?.entry?.written?.let {
        listOfNotNull(formats.day(it.at.toLocalDate()), formats.time(it)).joinToString(", ")
    }

    Row(
        modifier = Modifier.padding(start = if (task == null) 16.dp else 0.dp, top = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        task?.let { DoneBox(it, onTask) }

        Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            EntryMeta(
                message = message,
                written = date,
                task = task,
                tag = tagOf(relativePath),
                formats = formats,
                onDueClick = { onPicker(Picker.Due) },
                onLinkedClick = onLinked,
                onTagClick = { onPicker(Picker.Tag) },
            )
        }

        IconButton(onClick = onExpand) {
            SimpleIcon(
                imageVector = Icons.Rounded.OpenInFull,
                contentDescription = stringResource(R.string.open_large_editor),
            )
        }
        IconButton(onClick = onClose) {
            SimpleIcon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.close),
            )
        }
    }
}

@Composable
private fun CardText(vm: TextVM, hasFocus: Boolean, onGoTo: (fileName: String) -> Unit, modifier: Modifier = Modifier) {
    // null until the text was tapped: it is read first, with the keyboard already open
    var caret by rememberSaveable { mutableStateOf<Int?>(null) }
    val focusRequester = remember { FocusRequester() }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.saveNow()
    }

    LaunchedEffect(hasFocus) {
        if (hasFocus) focusRequester.requestFocus()
    }

    LaunchedEffect(vm) {
        caret?.let { vm.content.edit { selection = TextRange(it.coerceAtMost(length)) } }

        snapshotFlow { vm.content.selection }.drop(1).collect { caret = it.end }
    }

    GenericTextField(
        vm = vm,
        scrollState = rememberScrollState(),
        modifier = modifier,
        fieldModifier = Modifier.focusRequester(focusRequester),
        hasCaret = caret != null,
        onTap = { ref ->
            val isFollowed = ref != null && caret == null
            if (isFollowed) onGoTo(ref.fileName) else caret = vm.content.selection.end
            isFollowed
        },
    )

    if (caret != null) RefOffers(vm.content, vm.entries.collectAsState().value, vm.fileName)
}

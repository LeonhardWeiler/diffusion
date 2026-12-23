package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.ui.platform.LocalContext
import io.github.leonhardweiler.diffusion.helper.openUrlInBrowser
import io.github.leonhardweiler.diffusion.data.index.WebLink
import io.github.leonhardweiler.diffusion.data.index.Ref
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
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
import io.github.leonhardweiler.diffusion.ui.theme.TagTone
import io.github.leonhardweiler.diffusion.ui.theme.tagColor
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.textViewModel
import kotlinx.coroutines.flow.drop

private const val DIM = 0.6f

@Composable
internal fun ReadingCard(
    relativePath: String,
    vm: StreamViewModel,
    words: List<String>,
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
                color = tagColor(tagOf(relativePath), TagTone.Card),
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

                    message?.entry?.files?.takeIf { it.isNotEmpty() }?.let { files ->
                        HeldFiles(
                            player = vm.player,
                            modifier = Modifier.padding(start = 16.dp, end = 4.dp),
                            held = files.map { file ->
                                HeldFile(
                                    name = fileTitle(file.fileName),
                                    path = vm.absolutePath(file),
                                    onRemove = { vm.fileDetached(relativePath, before = textVM.detach(file.fileName)) },
                                    onClick = { onFile(file) },
                                )
                            },
                        )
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

                    CardText(textVM, words, hasFocus = picker == null, onGoTo, Modifier.weight(1f, fill = false))

                    if (task == null) {
                        val due by remember(textVM, formats) {
                            derivedStateOf { newDueIn(textVM.openedText, textVM.content.text, formats.now) }
                        }
                        due?.let {
                            Box(modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 16.dp)) {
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
    Row(
        modifier = Modifier.padding(start = if (task == null) 16.dp else 0.dp, top = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        task?.let { DoneBox(it, onTask) }

        Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            EntryMeta(
                message = message,
                written = message?.entry?.written?.let(formats::moment),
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
private fun CardText(
    vm: TextVM,
    words: List<String>,
    hasFocus: Boolean,
    onGoTo: (fileName: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // null until the text was tapped: it is read first, with the keyboard already open
    var caret by rememberSaveable { mutableStateOf<Int?>(null) }
    val focusRequester = remember { FocusRequester() }
    val context = LocalContext.current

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
        words = words,
        hasCaret = caret != null,
        onTap = { tapped ->
            val link = tapped.takeIf { caret == null }
            when (link) {
                is Ref -> onGoTo(link.fileName)
                is WebLink -> openUrlInBrowser(context, link.url)
                null -> caret = vm.content.selection.end
            }
            link != null
        },
    )

    if (caret != null) RefOffers(vm.content, vm.entries.collectAsState().value, vm.fileName)
}

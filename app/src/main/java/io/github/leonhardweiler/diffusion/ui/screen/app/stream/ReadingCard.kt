package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material.icons.rounded.CloseFullscreen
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
    isLarge: Boolean,
    onLarge: (Boolean) -> Unit,
    onGoTo: (fileName: String) -> Unit,
    onFile: (Entry) -> Unit,
    onLinked: (fileName: String) -> Unit,
) {
    var isPickingDue by rememberSaveable { mutableStateOf(false) }

    // a new tag moves the file, and the text stays open
    val openedAt = remember { relativePath }

    BackHandler { if (isPickingDue) isPickingDue = false else onClose() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = DIM))
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            .then(if (isLarge) Modifier else Modifier.safeDrawingPadding().padding(8.dp)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides rememberViewModelStoreOwner()) {
            val textVM = textViewModel(openedAt, onMissing = onClose)
                ?: return@CompositionLocalProvider
            val moved by rememberUpdatedState(onMoved)
            val changer = remember(textVM) {
                TagChanger(vm) { moves -> textVM.moveWith({ vm.retag(moves) }) { moved(it) } }
            }

            Surface(
                modifier = Modifier
                    .then(if (isLarge) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = if (isLarge) RectangleShape else RoundedCornerShape(20.dp),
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
                    isPickingDue = false
                    textVM.setTask(new)
                    vm.taskChanged(relativePath, before = task, new)
                }

                Column(Modifier.safeDrawingPadding()) {
                    CardBar(
                        relativePath = relativePath,
                        message = message,
                        formats = formats,
                        task = task,
                        onTask = ::setTask,
                        onDue = { isPickingDue = !isPickingDue },
                        onTag = {
                            isPickingDue = false
                            changer.open(listOf(relativePath), tagOf(relativePath))
                        },
                        onClose = onClose,
                        isLarge = isLarge,
                        onLarge = onLarge,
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

                    if (isPickingDue && task != null) DuePicker(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        due = task.due,
                        onPick = { setTask(task.copy(due = it)) },
                    )

                    CardText(
                        vm = textVM,
                        words = words,
                        isLarge = isLarge,
                        hasFocus = !isPickingDue && changer.edit == null,
                        onGoTo = onGoTo,
                        modifier = Modifier.weight(1f, fill = isLarge),
                    )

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

            TagChanging(changer, vm, Modifier.fillMaxSize().safeDrawingPadding())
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
    onDue: () -> Unit,
    onTag: () -> Unit,
    onClose: () -> Unit,
    isLarge: Boolean,
    onLarge: (Boolean) -> Unit,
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
                onDueClick = onDue,
                onLinkedClick = onLinked,
                onTagClick = onTag,
            )
        }

        IconButton(onClick = { onLarge(!isLarge) }) {
            SimpleIcon(
                imageVector = if (isLarge) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                contentDescription = stringResource(if (isLarge) R.string.close_large_editor else R.string.open_large_editor),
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
    isLarge: Boolean,
    hasFocus: Boolean,
    onGoTo: (fileName: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // null until the text was tapped: it is read first, in the small card with the keyboard already open.
    // Only a new text opens large, and it goes on being written.
    var caret by rememberSaveable { mutableStateOf(if (isLarge) vm.content.text.length else null) }
    val wantsFocus = hasFocus && (!isLarge || caret != null)
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val context = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.saveNow()
    }

    LaunchedEffect(isLarge) {
        if (isLarge && caret == null) focusManager.clearFocus()
    }

    LaunchedEffect(wantsFocus) {
        if (wantsFocus) focusRequester.requestFocus()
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
        onLink = { link ->
            when (link) {
                is Ref -> onGoTo(link.fileName)
                is WebLink -> openUrlInBrowser(context, link.url)
            }
        },
        onText = { caret = vm.content.selection.end },
    )

    if (caret != null) RefOffers(vm.content, vm.entries.collectAsState().value, vm.fileName)
}

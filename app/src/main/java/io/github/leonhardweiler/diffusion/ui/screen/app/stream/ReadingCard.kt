package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.tagOf
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.GenericTextField
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.textViewModel
import kotlinx.coroutines.flow.drop

private const val DIM = 0.6f

@Composable
internal fun ReadingCard(
    relativePath: String,
    vm: StreamViewModel,
    onMoved: (relativePath: String) -> Unit,
    onClose: () -> Unit,
    onExpand: () -> Unit,
) {
    var isPicking by rememberSaveable { mutableStateOf(false) }

    // a new tag moves the file, and the text stays open
    val openedAt = remember { relativePath }

    BackHandler { if (isPicking) isPicking = false else onClose() }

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
                Column {
                    CardBar(relativePath, vm, onTagClick = { isPicking = !isPicking }, onClose, onExpand)

                    if (isPicking) {
                        fun move(moves: Map<String, String>) {
                            isPicking = false
                            textVM.moveWith({ vm.retag(moves) }, onMoved)
                        }

                        TagPicker(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            current = tagOf(relativePath),
                            tags = vm.tags.collectAsState().value,
                            onPick = { move(vm.retagging(relativePath, it)) },
                            onRename = { tag, newTag -> move(vm.renaming(tag, newTag)) },
                        )
                    }

                    CardText(textVM, hasFocus = !isPicking, Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}

@Composable
private fun CardBar(
    relativePath: String,
    vm: StreamViewModel,
    onTagClick: () -> Unit,
    onClose: () -> Unit,
    onExpand: () -> Unit,
) {
    val rows by vm.rows.collectAsState()
    val formats = rememberEntryFormats()

    val written = remember(rows, relativePath) {
        rows.firstNotNullOfOrNull { row ->
            (row as? StreamRow.Message)?.entry?.takeIf { it.relativePath == relativePath }?.written
        }
    }
    val date = written?.let {
        listOfNotNull(formats.day(it.at.toLocalDate()), formats.time(it)).joinToString(", ")
    }

    Row(
        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) {
            EntryMeta(tagOf(relativePath), date, onTagClick)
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
private fun CardText(vm: TextVM, hasFocus: Boolean, modifier: Modifier = Modifier) {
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
        modifier = modifier.pointerInput(vm) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)

                if (waitForUpOrCancellation(PointerEventPass.Initial) != null) {
                    caret = vm.content.selection.end
                }
            }
        },
        fieldModifier = Modifier.focusRequester(focusRequester),
        hasCaret = caret != null,
    )
}

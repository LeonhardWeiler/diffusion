package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Due
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.signIn
import io.github.leonhardweiler.diffusion.ui.viewmodel.Change
import io.github.leonhardweiler.diffusion.ui.viewmodel.Results
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The list keeps this much free below its last entry. */
internal val STRIP_HEIGHT = 48.dp

private const val UNDO_MS = 10_000L
private const val FADE_IN_MS = 120
private const val FADE_OUT_MS = 90

/** So many entries away from the end, the way back is worth a button. */
private const val FAR_ENTRIES = 10

private sealed interface Offer {
    data class Tags(val word: String) : Offer
    data class Refs(val entries: List<Entry>) : Offer
    data class Date(val due: Due) : Offer
    data class Undo(val change: Change) : Offer
    data object Filters : Offer
    data object Tasks : Offer
}

/** Lies on top of the list, so that nothing in it moves when an offer comes or goes. Only the most urgent one is shown. */
@Composable
internal fun OfferStrip(
    vm: StreamViewModel,
    listState: LazyListState,
    formats: EntryFormats,
    results: Results?,
    isSearching: Boolean,
    isInTasks: Boolean,
    hasTasks: Boolean,
    isCovered: Boolean,
    onOnlyTasks: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val word = rememberTypedTag(vm.draft)
    val refs = rememberRefOffers(vm.draft, vm.entries.collectAsState().value, own = null)
    val due by remember(vm, formats) { derivedStateOf { dueIn(vm.draft.text, formats.now) } }
    val isTypingSign by remember(vm) { derivedStateOf { signIn(vm.query.text) != null } }
    val undo = vm.undo.value

    val offer = when {
        isSearching && undo != null && !isTypingSign -> Offer.Undo(undo)
        isSearching -> Offer.Filters
        word != null -> Offer.Tags(word)
        refs.isNotEmpty() -> Offer.Refs(refs)
        !isInTasks && due != null -> due?.let { Offer.Date(it) }
        undo != null -> Offer.Undo(undo)
        hasTasks -> Offer.Tasks
        else -> null
    }

    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(undo, isCovered) {
        if (undo == null || isCovered) return@LaunchedEffect
        delay(accessibility?.calculateRecommendedTimeoutMillis(UNDO_MS, containsText = true, containsControls = true) ?: UNDO_MS)
        vm.forgetUndo(undo)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .heightIn(min = STRIP_HEIGHT)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedContent(
            modifier = Modifier.weight(1f),
            targetState = offer,
            contentKey = { it?.javaClass },
            contentAlignment = Alignment.BottomStart,
            transitionSpec = { fadeIn(tween(FADE_IN_MS)) togetherWith fadeOut(tween(FADE_OUT_MS)) using null },
        ) { shown ->
            // full width, or the fading one jumps to the start of the other
            Box(Modifier.fillMaxWidth()) {
                when (shown) {
                    is Offer.Tags -> TagSuggestions(vm.draft, shown.word, vm.tags.collectAsState().value)
                    is Offer.Refs -> RefButtons(vm.draft, shown.entries)
                    is Offer.Date -> DueOffer(shown.due, formats, vm.isTask.value) { vm.isTask.value = it }
                    is Offer.Undo -> UndoButton(shown.change, onClick = vm::undoLast)
                    Offer.Filters -> FilterOffers(vm, results, formats)
                    Offer.Tasks -> OpenTasksButton(vm.openTasks.collectAsState().value, isInTasks, onOnlyTasks)
                    null -> {}
                }
            }
        }

        ToEndButton(listState)
    }
}

@Composable
private fun UndoButton(change: Change, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(ButtonShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            modifier = Modifier.weight(1f, fill = false),
            text = change.detail?.let { stringResource(change.text, it) } ?: stringResource(change.text),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = stringResource(R.string.undo),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ToEndButton(listState: LazyListState) {
    val isFar by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex >= FAR_ENTRIES } }
    val scope = rememberCoroutineScope()

    AnimatedVisibility(isFar, enter = fadeIn(tween(FADE_IN_MS)), exit = fadeOut(tween(FADE_OUT_MS))) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(role = Role.Button) { scope.launch { listState.animateScrollToItem(0) } },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.to_the_end))
        }
    }
}

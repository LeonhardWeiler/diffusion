package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import io.github.leonhardweiler.diffusion.ui.viewmodel.Stream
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Due
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.ui.viewmodel.Results
import io.github.leonhardweiler.diffusion.ui.viewmodel.Shown
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import kotlinx.coroutines.launch

/** The list keeps this much free below its last entry. */
internal val STRIP_HEIGHT = 48.dp

private const val FADE_IN_MS = 120
private const val FADE_OUT_MS = 90

/** So far from the end, the way back is worth a button. */
private val Far = 200.dp

private sealed interface Offer {
    data class Tags(val word: String) : Offer
    data class Refs(val entries: List<Entry>) : Offer
    data class Date(val due: Due) : Offer
    data object Filters : Offer
    data object Shown : Offer
}

/** Lies on top of the list, so that nothing in it moves when an offer comes or goes. Only the most urgent one is shown. */
@Composable
internal fun OfferStrip(
    vm: StreamViewModel,
    listState: LazyListState,
    formats: EntryFormats,
    results: Results?,
    isSearching: Boolean,
    stream: Stream,
    shown: Shown,
    isInLinked: Boolean,
    onShow: (Shown) -> Unit,
    modifier: Modifier = Modifier,
) {
    val word = rememberTypedTag(vm.draft)
    val refs = rememberRefOffers(vm.draft, vm.entries.collectAsState().value)
    val due by remember(vm, formats) { derivedStateOf { dueIn(vm.draft.text, formats.now) } }

    val offer = when {
        isSearching -> Offer.Filters
        word != null -> Offer.Tags(word)
        refs.isNotEmpty() -> Offer.Refs(refs)
        shown != Shown.Tasks && due != null -> due?.let { Offer.Date(it) }
        isInLinked -> null
        else -> Offer.Shown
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
        ) { offered ->
            // full width, or the fading one jumps to the start of the other
            Box(Modifier.fillMaxWidth()) {
                when (offered) {
                    is Offer.Tags -> TagSuggestions(vm.draft, offered.word, vm.tags.collectAsState().value)
                    is Offer.Refs -> RefButtons(offered.entries, onPick = vm.draft::insertRef)
                    is Offer.Date -> DueOffer(offered.due, formats, vm.isTask.value) { vm.isTask.value = it }
                    Offer.Filters -> FilterOffers(vm, results, formats)
                    Offer.Shown -> ShownButtons(stream, shown, onShow)
                    null -> {}
                }
            }
        }

        ToEndButton(listState)
    }
}

@Composable
private fun ShownButtons(stream: Stream, shown: Shown, onShow: (Shown) -> Unit) {
    val count = remember(stream) { stream.longNotes.count { it is StreamRow.Message } }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f, fill = false)) {
            OpenTasksButton(stream.openTasks, isOn = shown == Shown.Tasks) {
                onShow(if (it) Shown.Tasks else Shown.All)
            }
        }
        if (count > 0 || shown == Shown.LongNotes) ToggleButton(
            label = stringResource(R.string.long_notes, count),
            icon = if (shown == Shown.LongNotes) Icons.Rounded.Close else null,
            isOn = shown == Shown.LongNotes,
            onChange = { onShow(if (it) Shown.LongNotes else Shown.All) },
        )
    }
}

@Composable
private fun ToEndButton(listState: LazyListState) {
    val far = with(LocalDensity.current) { Far.toPx() }
    val isFar by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > far } }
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

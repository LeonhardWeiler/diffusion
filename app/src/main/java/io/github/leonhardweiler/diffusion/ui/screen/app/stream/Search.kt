package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Filter
import io.github.leonhardweiler.diffusion.data.index.Sign
import io.github.leonhardweiler.diffusion.data.index.named
import io.github.leonhardweiler.diffusion.data.index.signIn
import io.github.leonhardweiler.diffusion.data.index.startingWith
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.viewmodel.Results
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchTopBar(vm: StreamViewModel, formats: EntryFormats, onClose: () -> Unit) {
    val filters by vm.filters
    val focusRequester = remember { FocusRequester() }
    var wasFocused by rememberSaveable { mutableStateOf(false) }

    fun typedFilter(query: CharSequence) = signIn(query)?.let { (sign, typed) ->
        vm.results.value?.takeIf { it.sign == sign }?.offered?.named(typed, formats::label)
    }

    LaunchedEffect(Unit) {
        if (!wasFocused) focusRequester.requestFocus()
        wasFocused = true
    }

    TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (filters.isNotEmpty()) Row(
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .horizontalScroll(rememberScrollState(), reverseScrolling = true),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    filters.forEach { filter ->
                        FilterButton(filter, formats, isSet = true) { vm.removeFilter(filter) }
                    }
                }

                BasicTextField(
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            val removes = event.key == Key.Backspace && vm.query.text.isEmpty() && filters.isNotEmpty()
                            if (removes && event.type == KeyEventType.KeyDown) vm.removeFilter(filters.last())
                            removes
                        },
                    state = vm.query,
                    inputTransformation = {
                        if (length > originalText.length && asCharSequence().endsWith(' ')) {
                            typedFilter(asCharSequence().dropLast(1))?.let {
                                delete(length - 1, length)
                                vm.addFilter(it, this)
                            }
                        }
                    },
                    onKeyboardAction = { performDefault ->
                        typedFilter(vm.query.text)?.let(vm::addFilter) ?: performDefault()
                    },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorator = { field ->
                        Box(Modifier.padding(vertical = 12.dp)) {
                            if (vm.query.text.isEmpty() && filters.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.search),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            field()
                        }
                    },
                )
            }
        },
        actions = {
            IconButton(onClick = onClose) {
                SimpleIcon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close_search),
                )
            }
        },
    )
}

@Composable
private fun FilterButton(filter: Filter, formats: EntryFormats, isSet: Boolean, onClick: () -> Unit) {
    TagButton(
        tag = (filter as? Filter.Tag)?.name,
        label = "${filter.sign.char}${formats.label(filter)}",
        isSet = isSet,
        onClick = onClick,
    )
}

/** What the sign that is being typed can become, or else the signs. */
@Composable
internal fun FilterOffers(vm: StreamViewModel, results: Results?, formats: EntryFormats) {
    val typing by remember(vm) { derivedStateOf { signIn(vm.query.text) } }
    val (sign, typed) = typing ?: (null to "")

    val offered = results?.takeIf { it.sign == sign }?.offered?.startingWith(typed, formats::label)

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (sign == null) items(Sign.entries) {
            TagButton(tag = null, label = stringResource(it.label), isSet = false) {
                val text = vm.query.text.trimEnd()
                vm.query.setTextAndPlaceCursorAtEnd(if (text.isEmpty()) "${it.char}" else "$text ${it.char}")
            }
        }
        else if (offered?.isEmpty() == true) item {
            Text(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                text = stringResource(R.string.nothing_fits),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else items(offered.orEmpty()) { filter ->
            FilterButton(filter, formats, isSet = false) { vm.addFilter(filter) }
        }
    }
}

private val Sign.label
    get() = when (this) {
        Sign.Tag -> R.string.sign_tag
        Sign.Kind -> R.string.sign_kind
        Sign.Date -> R.string.sign_date
    }

@Composable
internal fun NothingExact() {
    Text(
        text = stringResource(R.string.nothing_exact),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
internal fun NothingFound(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.nothing_found),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

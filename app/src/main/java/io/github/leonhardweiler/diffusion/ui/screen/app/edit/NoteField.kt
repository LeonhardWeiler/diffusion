package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import android.util.TypedValue
import android.view.WindowInsets
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import io.github.leonhardweiler.diffusion.data.index.Link
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.hitStyle
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.rememberRefTargets
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import kotlin.math.roundToInt

private val scrollSaver = listSaver<NoteScroll, Int>({ listOf(it.top, it.hit) }, { NoteScroll(it[0], it[1]) })

/** Marks [words], and shows the first of them until it is scrolled. The [caret] is null until the text was tapped. */
@Composable
internal fun NoteField(
    vm: TextVM,
    words: List<String>,
    caret: Int?,
    onCaret: (Int) -> Unit,
    wantsFocus: Boolean,
    isRead: Boolean,
    onLink: (Link) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val ink = NoteInk(
        text = LocalContentColor.current,
        dim = colors.onSurfaceVariant.copy(alpha = 0.6f),
        accent = colors.primary,
        onAccent = colors.onPrimary,
        hit = hitStyle().background,
        density = density,
    )
    val style = MaterialTheme.typography.bodyLarge
    val padding = TextFieldDefaults.contentPaddingWithoutLabel()
    val direction = LocalLayoutDirection.current
    val targets = rememberRefTargets(vm.entries.collectAsState().value, vm.fileName)
    val scroll = rememberSaveable(saver = scrollSaver) { NoteScroll(0, 0) }

    val field = remember(vm, context, ink) {
        NoteEditText(context, vm, ink, caret, targets, words, scroll).apply {
            with(density) {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, style.fontSize.toPx())
                letterSpacing = style.letterSpacing.toPx() / style.fontSize.toPx()
                setLineHeight(style.lineHeight.roundToPx())
                val side = padding.calculateStartPadding(direction).roundToPx()
                setPadding(side, padding.calculateTopPadding().roundToPx(), side, padding.calculateBottomPadding().roundToPx())
            }
            open(caret)
        }
    }

    DisposableEffect(field) {
        vm.content.field = field::edit
        onDispose { vm.content.field = null }
    }

    LaunchedEffect(field, wantsFocus) {
        if (!wantsFocus) return@LaunchedEffect
        field.requestFocus()
        field.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    LaunchedEffect(field, isRead) {
        if (!isRead) return@LaunchedEffect
        field.clearFocus()
        field.windowInsetsController?.hide(WindowInsets.Type.ime())
    }

    val scrollable = remember(field) { scrollOf(field) }
    val overscroll = rememberOverscrollEffect()

    key(field) {
        AndroidView(
            factory = { field },
            modifier = modifier
                .overscroll(overscroll)
                .scrollable(scrollable, Orientation.Vertical, overscrollEffect = overscroll),
            update = {
                it.onLink = onLink
                it.onCaret = onCaret
                it.targets = targets
                it.words = words
            },
        )
    }
}

/** Android's own field neither flings nor stretches at its ends. */
private fun scrollOf(field: NoteEditText): ScrollableState {
    var rest = 0f
    val state = ScrollableState { delta ->
        val target = field.scrollY + rest - delta
        val reached = target.coerceIn(0f, field.maxScroll().toFloat())
        field.scrollTo(0, reached.roundToInt())
        rest = reached - field.scrollY
        delta + target - reached
    }
    return object : ScrollableState by state {
        override val canScrollForward get() = field.scrollY < field.maxScroll()
        override val canScrollBackward get() = field.scrollY > 0
    }
}

package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Written
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val MESSAGE_LINES = 8
private const val TITLED_LINES = 3

private val EntryShape = RoundedCornerShape(16.dp)

internal class EntryFormats(
    private val time: DateTimeFormatter,
    private val day: DateTimeFormatter,
    private val dayOfAnotherYear: DateTimeFormatter,
) {
    fun time(written: Written): String? = if (written.exact) time.format(written.at) else null

    @Composable
    fun day(day: LocalDate): String {
        val today = LocalDate.now()

        return when {
            day == today -> stringResource(R.string.today)
            day == today.minusDays(1) -> stringResource(R.string.yesterday)
            day.year == today.year -> this.day.format(day)
            else -> dayOfAnotherYear.format(day)
        }
    }
}

@Composable
internal fun rememberEntryFormats(): EntryFormats {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale

    return remember(context, locale) {
        fun format(skeleton: String) =
            DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

        EntryFormats(
            time = format(if (DateFormat.is24HourFormat(context)) "Hm" else "hm"),
            day = format("EEEdMMMM"),
            dayOfAnotherYear = format("EEEdMMMMyyyy"),
        )
    }
}

@Composable
internal fun DayHeading(day: LocalDate, formats: EntryFormats) {
    Text(
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
        text = formats.day(day),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun EntryRow(entry: Entry, formats: EntryFormats, onClick: () -> Unit, onTag: () -> Unit) {
    val changeTag = stringResource(R.string.change_tag)

    Swipeable(
        icon = Icons.Rounded.Tag,
        onSwiped = onTag,
        modifier = Modifier
            .padding(bottom = 8.dp)
            .semantics {
                customActions = listOf(CustomAccessibilityAction(changeTag) { onTag(); true })
            },
    ) { swiped ->
        Column(
            modifier = swiped
                .fillMaxWidth()
                .clip(EntryShape)
                .background(entryColor(entry.tag))
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            entry.title?.let { title ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!entry.isNote) Icon(Icons.Rounded.AttachFile, contentDescription = null)

                    Text(
                        text = title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            if (entry.text.isNotEmpty()) {
                Text(
                    text = entry.text,
                    maxLines = if (entry.title == null) MESSAGE_LINES else TITLED_LINES,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            EntryMeta(entry.tag, formats.time(entry.written))
        }
    }
}

@Composable
internal fun EntryMeta(tag: String?, written: String?, onTagClick: (() -> Unit)? = null) {
    if (tag == null && written == null && onTagClick == null) return

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        written?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (tag != null || onTagClick != null) TagChip(tag, onTagClick)
    }
}

@Composable
internal fun entryColor(tag: String?): Color =
    if (tag == null) MaterialTheme.colorScheme.surfaceContainerHigh
    else hue(tag, dark = 0.15f, light = 0.92f)

@Composable
internal fun hue(tag: String, dark: Float, light: Float): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // neighbouring hashes get hues that are far apart
    return Color.hsl(
        hue = (tag.hashCode() * 137).mod(360).toFloat(),
        saturation = 0.35f,
        lightness = if (isDark) dark else light,
    )
}

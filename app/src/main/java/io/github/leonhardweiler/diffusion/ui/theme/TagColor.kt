package io.github.leonhardweiler.diffusion.ui.theme

import io.github.leonhardweiler.diffusion.data.repo.freeHue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What a tag colours, as lightness and chroma in oklch: every hue then looks equally bright. */
enum class TagTone(
    private val dark: Pair<Float, Float>,
    private val light: Pair<Float, Float>,
    internal val untagged: @Composable () -> Color,
) {
    Card(0.235f to 0.042f, 0.955f to 0.022f, { MaterialTheme.colorScheme.surfaceContainerHigh }),
    Chip(0.32f to 0.065f, 0.89f to 0.055f, { MaterialTheme.colorScheme.surfaceContainerHighest }),
    Text(0.87f to 0.1f, 0.38f to 0.1f, { MaterialTheme.colorScheme.onSurface }),
    Swipe(0.5f to 0.13f, 0.58f to 0.14f, { MaterialTheme.colorScheme.secondaryContainer });

    internal fun of(hue: Int, isDark: Boolean): Color {
        val (lightness, chroma) = if (isDark) dark else light
        val angle = hue * PI / 180

        return Color(lightness, (chroma * cos(angle)).toFloat(), (chroma * sin(angle)).toFloat(), 1f, ColorSpaces.Oklab)
            .convert(ColorSpaces.Srgb)
    }
}

@Composable
fun tagColor(tag: String?, tone: TagTone): Color =
    if (tag == null) tone.untagged() else LocalTagHues.current.let { hueColor(it[tag] ?: freeHue(it.values), tone) }

@Composable
fun hueColor(hue: Int, tone: TagTone): Color =
    tone.of(hue, isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f)

val LocalTagHues = compositionLocalOf { emptyMap<String, Int>() }

package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import android.graphics.ImageDecoder
import android.graphics.Rect
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil

private const val TAG = "Photo"

private const val KEPT_BYTES = 32_000_000

private data class Wanted(val path: String, val size: IntSize)

/** [image] is null if the file can not be shown. */
private class Decoded(val image: ImageBitmap?, val bytes: Int, val changed: Long)

private val kept = object : LruCache<Wanted, Decoded>(KEPT_BYTES) {
    override fun sizeOf(key: Wanted, value: Decoded) = value.bytes
}

private val decoding = Dispatchers.IO.limitedParallelism(2)

/** Fills [size] with the file at [path], or says its [name] if it can not be shown. */
@Composable
internal fun Photo(path: String, name: String, size: DpSize, modifier: Modifier = Modifier) {
    val pixels = with(LocalDensity.current) { IntSize(size.width.roundToPx(), size.height.roundToPx()) }
    val wanted = Wanted(path, pixels)
    var decoded by remember(wanted) { mutableStateOf(kept[wanted]) }

    LaunchedEffect(wanted) {
        decoded = withContext(decoding) { decode(wanted, decoded) }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        val image = decoded?.image

        if (image != null) Image(image, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (decoded != null) Text(
            modifier = Modifier.padding(8.dp),
            text = name,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun decode(wanted: Wanted, before: Decoded?): Decoded {
    val file = File(wanted.path)
    val changed = file.lastModified()
    if (before?.changed == changed) return before

    val bitmap = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val (width, height) = wanted.size
            val scale = maxOf(width / info.size.width.toFloat(), height / info.size.height.toFloat())
            if (scale >= 1f) return@decodeBitmap

            val scaledWidth = ceil(info.size.width * scale).toInt()
            val scaledHeight = ceil(info.size.height * scale).toInt()
            val left = (scaledWidth - width) / 2
            val top = (scaledHeight - height) / 2
            decoder.setTargetSize(scaledWidth, scaledHeight)
            decoder.crop = Rect(left, top, left + width, top + height)
        }
    }.onFailure { Log.w(TAG, "could not show a photo", it) }.getOrNull()

    return Decoded(bitmap?.asImageBitmap(), bytes = bitmap?.allocationByteCount ?: 1, changed).also { kept.put(wanted, it) }
}

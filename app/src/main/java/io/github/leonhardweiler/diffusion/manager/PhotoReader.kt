package io.github.leonhardweiler.diffusion.manager

import android.graphics.ImageDecoder
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val TAG = "PhotoReader"

/** Enough for the small print of a photographed page. */
private const val LONGEST_SIDE = 3_000

private const val SECONDS_PER_PHOTO = 30L

/** Empty if there is none or [path] is no picture, null if it failed. Blocks. */
internal fun textInPhoto(path: String): String? {
    val bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(path))) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (longest > LONGEST_SIDE) decoder.setTargetSize(
                (info.size.width * LONGEST_SIDE / longest).coerceAtLeast(1),
                (info.size.height * LONGEST_SIDE / longest).coerceAtLeast(1),
            )
        }
    } catch (e: IOException) {
        Log.w(TAG, "could not decode a photo: ${e.javaClass.simpleName}")
        return ""
    }

    return try {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { reader ->
            Tasks.await(reader.process(InputImage.fromBitmap(bitmap, 0)), SECONDS_PER_PHOTO, TimeUnit.SECONDS).text
        }
    } catch (e: ExecutionException) {
        val cause = e.cause
        if (cause is MlKitException && cause.errorCode == MlKitException.UNAVAILABLE) throw NotNow("no model for photos")
        Log.w(TAG, "could not read a photo", cause)
        null
    } catch (_: TimeoutException) {
        throw NotNow("reading a photo takes too long")
    } finally {
        bitmap.recycle()
    }
}

package io.github.leonhardweiler.diffusion.helper

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/** What another app handed over, until the stream takes it. */
data class Shared(val text: String, val uris: List<Uri>)

operator fun Shared?.plus(other: Shared): Shared =
    if (this == null) other else Shared(joinedDraft(text, other.text), uris + other.uris)

fun joinedDraft(draft: String, text: String): String =
    listOf(draft.trimEnd(), text.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")

/** A browser hands over the title of a page only as the subject. */
fun sharedText(subject: String?, text: String?): String = when {
    text.isNullOrBlank() -> ""
    subject.isNullOrBlank() || subject.trim() in text -> text.trim()
    else -> "${subject.trim()}\n${text.trim()}"
}

/** Null if [intent] shares nothing. */
fun sharedIn(intent: Intent): Shared? {
    val uris = when (intent.action) {
        Intent.ACTION_SEND ->
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> return null
    }

    return Shared(
        text = sharedText(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()),
        uris = uris,
    ).takeIf { it.text.isNotEmpty() || it.uris.isNotEmpty() }
}

package io.github.leonhardweiler.diffusion.manager.git

import org.eclipse.jgit.diff.RawText
import org.eclipse.jgit.diff.RawTextComparator
import org.eclipse.jgit.merge.MergeAlgorithm
import org.eclipse.jgit.merge.MergeFormatter
import java.io.ByteArrayOutputStream

/** Merges by line, as a sync does: what cannot be joined stays, both versions between conflict markers. */
fun mergeTexts(base: String, ours: String, theirs: String): String {
    if (ours == base || ours == theirs) return theirs
    if (theirs == base) return ours

    val merged = MergeAlgorithm().merge(
        RawTextComparator.DEFAULT,
        RawText(base.toByteArray()),
        RawText(ours.toByteArray()),
        RawText(theirs.toByteArray()),
    )

    return ByteArrayOutputStream()
        .also { MergeFormatter().formatMerge(it, merged, listOf("base", "typed", "synced"), Charsets.UTF_8) }
        .toString(Charsets.UTF_8.name())
}

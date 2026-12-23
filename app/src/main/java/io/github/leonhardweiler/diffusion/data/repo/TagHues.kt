package io.github.leonhardweiler.diffusion.data.repo

/** Hues in oklch. Each one is far from those before it, so that the first tags differ the most. */
val TagHues = listOf(265, 145, 55, 325, 205, 25, 85, 295, 175, 355, 115, 235)

fun freeHue(used: Collection<Int>): Int = TagHues.minBy { hue -> used.count { it == hue } }

fun withHues(known: Map<String, Int>, tags: Collection<String>): Map<String, Int> =
    (tags - known.keys).sorted().fold(known) { hues, tag -> hues + (tag to freeHue(hues.values)) }

internal fun huesIn(stored: String): Map<String, Int> = stored.lineSequence()
    .filter { it.isNotEmpty() }
    .associate { it.substringAfter(' ') to it.substringBefore(' ').toInt() }

internal fun storedHues(hues: Map<String, Int>): String =
    hues.entries.joinToString("\n") { (tag, hue) -> "$hue $tag" }

package io.github.leonhardweiler.diffusion.helper

fun getParentPath(path: String) = path.substringBeforeLast(
    delimiter = "/",
    missingDelimiterValue = ""
)

fun removeFirstAndLastSlash(input: String): String =
    input.removePrefix("/").removeSuffix("/")

package io.github.leonhardweiler.diffusion.data.index

import io.github.leonhardweiler.diffusion.manager.isExtensionSupported
import io.github.leonhardweiler.diffusion.ui.model.FileExtension
import java.time.Instant

data class NoteHeader(
    val relativePath: String,
    val lastModifiedTimeMillis: Long,
) {
    val fileName = relativePath.substringAfterLast("/")

    fun nameWithoutExtension(): String =
        fileName.substringBeforeLast(".", missingDelimiterValue = fileName)

    fun isNote(): Boolean =
        isExtensionSupported(fileName.substringAfterLast(".", missingDelimiterValue = ""))
}

data class Note(
    val relativePath: String,
    val content: String,
    val lastModifiedTimeMillis: Long = Instant.now().toEpochMilli(),
) {
    val fileName get() = relativePath.substringAfterLast("/")

    fun fileExtension(): FileExtension =
        FileExtension.match(fileName.substringAfterLast(".", missingDelimiterValue = ""))

    override fun toString() = relativePath
}

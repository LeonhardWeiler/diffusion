package io.github.leonhardweiler.diffusion.ui.model

import io.github.leonhardweiler.diffusion.data.index.NoteFolder
import io.github.leonhardweiler.diffusion.manager.isExtensionSupported

data class FolderModel(
    val noteFolder: NoteFolder,
    val noteCount: Int,
    val lastModifiedTimeMillis: Long,
)

data class NoteHeader(
    val relativePath: String,
    val lastModifiedTimeMillis: Long,
    val id: Int,
    val fileName: String,
) {
    fun nameWithoutExtension(): String =
        fileName.substringBeforeLast(".", missingDelimiterValue = fileName)

    fun extension(): String = fileName.substringAfterLast(".", missingDelimiterValue = "")

    fun isNote(): Boolean = isExtensionSupported(extension())
}

// By id, because a changed row is a different value.
fun List<NoteHeader>.holds(note: NoteHeader): Boolean = any { it.id == note.id }

fun List<NoteHeader>.without(note: NoteHeader): List<NoteHeader> =
    filterNot { it.id == note.id }

fun List<NoteFolder>.holds(folder: NoteFolder): Boolean = any { it.id == folder.id }

fun List<NoteFolder>.without(folder: NoteFolder): List<NoteFolder> =
    filterNot { it.id == folder.id }

data class GridNote(
    val note: NoteHeader,
    val isUnique: Boolean,
)

sealed interface GridItem {
    data class ParentFolder(val relativePath: String) : GridItem

    data class Folder(val folder: FolderModel) : GridItem

    data class Note(val gridNote: GridNote) : GridItem

    fun key(): String = when (this) {
        is ParentFolder -> ".."
        is Folder -> "f${folder.noteFolder.id}"
        is Note -> "n${gridNote.note.id}"
    }
}

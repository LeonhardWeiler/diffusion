package io.github.leonhardweiler.diffusion.ui.viewmodel

import io.github.leonhardweiler.diffusion.data.index.IndexState
import io.github.leonhardweiler.diffusion.data.index.foldersIn
import io.github.leonhardweiler.diffusion.data.index.search
import io.github.leonhardweiler.diffusion.helper.getParentPath
import io.github.leonhardweiler.diffusion.ui.model.GridItem
import io.github.leonhardweiler.diffusion.ui.model.GridNote
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal data class ListInput(
    val state: IndexState,
    val folderPath: String,
    val query: String,
    val sortDates: Map<Int, Long>,
)

internal fun ListInput.gridItems(): Flow<List<GridItem>> =
    state.search(folderPath, query, sortDates).map(::itemsOf)

private fun ListInput.itemsOf(notes: List<NoteHeader>): List<GridItem> {
    val duplicated = notes
        .groupingBy { it.fileName }
        .eachCount()

    return buildList {
        if (query.isEmpty()) {
            if (folderPath.isNotEmpty()) {
                add(GridItem.ParentFolder(getParentPath(folderPath)))
            }
            state.foldersIn(folderPath, sortDates)
                .forEach { add(GridItem.Folder(it)) }
        }

        notes.forEach { note ->
            add(
                GridItem.Note(
                    GridNote(
                        note = note,
                        isUnique = duplicated[note.fileName] == 1,
                    )
                )
            )
        }
    }
}

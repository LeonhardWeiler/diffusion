package io.github.leonhardweiler.diffusion.ui.screen.app.grid

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.helper.openFileWithAnotherApp
import io.github.leonhardweiler.diffusion.ui.component.CustomDropDown
import io.github.leonhardweiler.diffusion.ui.component.CustomDropDownModel
import io.github.leonhardweiler.diffusion.ui.model.GridNote
import io.github.leonhardweiler.diffusion.ui.viewmodel.GridViewModel

@Composable
internal fun NoteActionsDropdown(
    vm: GridViewModel,
    gridNote: GridNote,
    isSelecting: Boolean,
    dropDownExpanded: MutableState<Boolean>,
    onDeleteRequest: () -> Unit,
    onRenameRequest: () -> Unit,
    clickPosition: MutableState<Offset>,
) {
    if (!dropDownExpanded.value) return

    val context = LocalContext.current

    Box {
        CustomDropDown(
            expanded = dropDownExpanded,
            shape = MaterialTheme.shapes.medium,
            options = listOfNotNull(
                if (!isSelecting) CustomDropDownModel(
                    text = stringResource(R.string.rename_or_move),
                    onClick = onRenameRequest) else null,
                CustomDropDownModel(
                    text = stringResource(R.string.delete_this_file),
                    onClick = onDeleteRequest),
                CustomDropDownModel(
                    text = stringResource(R.string.open_with_another_app_action),
                    onClick = {
                        openFileWithAnotherApp(context, vm.absolutePath(gridNote.note))
                    }),
                if (!isSelecting) CustomDropDownModel(
                    text = stringResource(R.string.select_multiple_notes),
                    onClick = { vm.selectNote(gridNote.note, true) }) else null,
            ),
            clickPosition = clickPosition
        )
    }
}

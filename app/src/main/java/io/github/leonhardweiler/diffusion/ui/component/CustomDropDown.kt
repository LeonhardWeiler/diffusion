package io.github.leonhardweiler.diffusion.ui.component

import androidx.compose.foundation.background
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class CustomDropDownModel(
    val text: String,
    val onClick: () -> Unit
)

@Composable
fun CustomDropDown(
    expanded: MutableState<Boolean>,
    options: List<CustomDropDownModel>,
) {
    DropdownMenu(
        expanded = expanded.value,
        onDismissRequest = { expanded.value = false },
        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceColorAtElevation(15.dp)),
    ) {
        options.forEach { model ->
            DropdownMenuItem(
                text = { Text(text = model.text) },
                onClick = {
                    expanded.value = false
                    model.onClick()
                },
            )
        }
    }
}

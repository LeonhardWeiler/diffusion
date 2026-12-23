package io.github.leonhardweiler.diffusion.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R

private val SidePadding = 18.dp

@Composable
fun SettingsPage(
    title: String,
    onBackClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppPage(title = title, onBackClick = onBackClick) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
            content = content,
        )
    }
}

@Composable
fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            modifier = Modifier
                .padding(horizontal = SidePadding)
                .semantics { heading() },
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp), content = content)
        }
    }
}

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    detail: String? = null,
    icon: ImageVector? = null,
    color: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    end: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = SidePadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        icon?.let {
            SimpleIcon(
                modifier = Modifier.size(22.dp),
                imageVector = it,
                contentDescription = null,
                tint = if (color == MaterialTheme.colorScheme.onSurface) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    color
                },
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = color)

            if (!description.isNullOrEmpty()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        detail?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        end?.invoke()
    }
}

@Composable
fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsRow(
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange),
        title = title,
        description = description,
        end = { Switch(checked = checked, onCheckedChange = null) },
    )
}

@Composable
fun <T> ChoiceRow(
    title: String,
    icon: ImageVector,
    options: List<T>,
    chosen: T,
    onChoose: (T) -> Unit,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }

    SettingsRow(
        title = title,
        icon = icon,
        detail = chosen.toString(),
        onClick = { isOpen = !isOpen },
        end = {
            SimpleIcon(
                imageVector = if (isOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )

    AnimatedVisibility(isOpen) {
        Column(modifier = Modifier.padding(start = 36.dp)) {
            options.forEach { option ->
                SettingsRow(
                    modifier = Modifier.selectable(option == chosen, role = Role.RadioButton) {
                        onChoose(option)
                        isOpen = false
                    },
                    title = option.toString(),
                    end = if (option == chosen) {
                        {
                            SimpleIcon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
fun TextRow(
    title: String,
    value: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    onSave: (String) -> Unit,
) {
    var isEditing by rememberSaveable { mutableStateOf(false) }

    if (!isEditing) {
        SettingsRow(
            title = title,
            description = value.ifEmpty { stringResource(R.string.none) },
            onClick = { isEditing = true },
        )
        return
    }

    val draft = rememberTextFieldState(value)
    val focus = remember { FocusRequester() }
    val save = {
        onSave(draft.text.trim().toString())
        isEditing = false
    }

    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler { isEditing = false }

    OutlinedTextField(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SidePadding, vertical = 8.dp)
            .focusRequester(focus),
        state = draft,
        label = { Text(title) },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        onKeyboardAction = { save() },
        trailingIcon = {
            Row {
                IconButton(onClick = { isEditing = false }) {
                    SimpleIcon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                    )
                }
                IconButton(onClick = save) {
                    SimpleIcon(
                        imageVector = Icons.Default.Check,
                        contentDescription = stringResource(R.string.save),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
    )
}

@Composable
fun ConfirmRow(
    title: String,
    description: String,
    icon: ImageVector,
    question: String,
    onConfirm: () -> Unit,
) {
    var isAsking by rememberSaveable { mutableStateOf(false) }

    SettingsRow(
        title = title,
        description = if (isAsking) question else description,
        icon = icon,
        color = MaterialTheme.colorScheme.error,
        onClick = { isAsking = !isAsking },
    )

    if (isAsking) {
        val buttons = remember { BringIntoViewRequester() }

        LaunchedEffect(Unit) {
            withFrameNanos { }
            buttons.bringIntoView()
        }

        Row(
            modifier = Modifier
                .bringIntoViewRequester(buttons)
                .fillMaxWidth()
                .padding(horizontal = SidePadding, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = { isAsking = false }) {
                Text(stringResource(R.string.cancel))
            }
            Button(
                onClick = {
                    isAsking = false
                    onConfirm()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(title)
            }
        }
    }
}

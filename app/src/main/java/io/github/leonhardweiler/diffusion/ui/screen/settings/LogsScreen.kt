package io.github.leonhardweiler.diffusion.ui.screen.settings

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.ui.component.AppPage
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private enum class LogLevel(val label: Int, val letter: Char) {
    ERROR(R.string.log_errors, 'E'),
    WARNING(R.string.log_warnings, 'W'),
    INFO(R.string.log_info, 'I'),
    DEBUG(R.string.log_all, 'D'),
}

@Composable
fun LogsScreen(
    onBackClick: () -> Unit,
) {
    var level by rememberSaveable { mutableStateOf(LogLevel.ERROR) }
    val lines by produceState(emptyList(), level) {
        value = withContext(Dispatchers.IO) { newestLogsFirst(level) }
    }

    AppPage(
        title = stringResource(R.string.logs),
        onBackClick = onBackClick,
        disableVerticalScroll = true,
        actions = {
            val clipboard = LocalClipboard.current
            val scope = rememberCoroutineScope()

            IconButton(
                onClick = {
                    val log = lines.asReversed().joinToString("\n")
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, log)))
                    }
                }
            ) {
                SimpleIcon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.copy_all_logs)
                )
            }
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LogLevel.entries.forEach {
                FilterChip(
                    selected = it == level,
                    onClick = { level = it },
                    label = { Text(stringResource(it.label)) },
                )
            }
        }

        SelectionContainer {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                reverseLayout = true,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Top),
            ) {
                items(lines) {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

private fun newestLogsFirst(level: LogLevel): List<String> = try {
    ProcessBuilder("logcat", "-d", "--format=time", "*:${level.letter}")
        .start()
        .inputStream
        .bufferedReader()
        .useLines { it.toList().asReversed() }
} catch (e: IOException) {
    listOf(e.message.orEmpty())
}

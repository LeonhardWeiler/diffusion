package io.github.leonhardweiler.diffusion.ui.screen.settings

import android.content.ClipData
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonhardweiler.diffusion.BuildConfig
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.Before
import io.github.leonhardweiler.diffusion.data.OnDayBefore
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.ui.component.ChoiceRow
import io.github.leonhardweiler.diffusion.ui.component.SettingsGroup
import io.github.leonhardweiler.diffusion.ui.component.SettingsPage
import io.github.leonhardweiler.diffusion.ui.component.SettingsRow
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.theme.Theme
import io.github.leonhardweiler.diffusion.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

private const val SOURCE_URL = "https://github.com/LeonhardWeiler/diffusion"
private val VERSION =
    "${BuildConfig.VERSION_NAME}-${BuildConfig.BUILD_TYPE}-${BuildConfig.GIT_HASH.take(7)}"

@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    onShowLogs: () -> Unit,
    onAddRepo: () -> Unit,
    onRepoSettings: (RepoSession) -> Unit,
    onRepoChanged: () -> Unit,
    vm: SettingsViewModel
) {
    SettingsPage(title = stringResource(R.string.settings), onBackClick = onBackClick) {
        SettingsGroup(stringResource(R.string.repositories)) {
            val repos by vm.repos.collectAsStateWithLifecycle()

            repos.forEach { repo ->
                RepositoryRow(
                    repo = repo,
                    isShown = repo.id == vm.activeRepo.id,
                    onClick = { vm.switchTo(repo, onRepoChanged) },
                    onSettingsClick = { onRepoSettings(repo) },
                )
            }

            SettingsRow(
                title = stringResource(R.string.add_repository),
                icon = Icons.Default.Add,
                onClick = onAddRepo,
            )
        }

        SettingsGroup(stringResource(R.string.appearance)) {
            val theme by vm.prefs.theme.getAsState()
            ChoiceRow(
                title = stringResource(R.string.theme),
                icon = Icons.Default.Palette,
                options = Theme.entries,
                chosen = theme,
                onChoose = { vm.update { vm.prefs.theme.update(it) } },
            )
        }

        SettingsGroup(stringResource(R.string.reminders)) {
            val onDayBefore by vm.prefs.remindOnDayBefore.getAsState()
            ChoiceRow(
                title = stringResource(R.string.remind_on_day_before),
                icon = Icons.Default.Event,
                options = OnDayBefore.entries,
                chosen = onDayBefore,
                onChoose = { vm.updateReminders { vm.prefs.remindOnDayBefore.update(it) } },
            )

            val before by vm.prefs.remindBefore.getAsState()
            ChoiceRow(
                title = stringResource(R.string.remind_before),
                icon = Icons.Default.Schedule,
                options = Before.entries,
                chosen = before,
                onChoose = { vm.updateReminders { vm.prefs.remindBefore.update(it) } },
            )

            var areBlocked by remember { mutableStateOf(false) }
            LifecycleResumeEffect(Unit) {
                areBlocked = MyApp.appModule.reminders.areBlocked
                onPauseOrDispose { }
            }

            if (areBlocked) {
                val context = LocalContext.current
                SettingsRow(
                    title = stringResource(R.string.notifications_blocked),
                    description = stringResource(R.string.notifications_allow),
                    icon = Icons.Default.NotificationsOff,
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    },
                )
            }
        }

        SettingsGroup(stringResource(R.string.about)) {
            val uriHandler = LocalUriHandler.current
            val clipboard = LocalClipboard.current
            val scope = rememberCoroutineScope()

            SettingsRow(
                title = stringResource(R.string.report_an_issue),
                icon = Icons.Default.BugReport,
                onClick = { uriHandler.openUri("$SOURCE_URL/issues") },
            )
            SettingsRow(
                title = stringResource(R.string.logs),
                icon = Icons.AutoMirrored.Filled.Article,
                onClick = onShowLogs,
            )
            SettingsRow(
                title = stringResource(R.string.source_code),
                icon = Icons.Default.Code,
                onClick = { uriHandler.openUri(SOURCE_URL) },
            )
            SettingsRow(
                title = stringResource(R.string.version),
                description = VERSION,
                icon = Icons.Default.Info,
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, VERSION)))
                    }
                },
            )
        }
    }
}

@Composable
private fun RepositoryRow(
    repo: RepoSession,
    isShown: Boolean,
    onClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    SettingsRow(
        modifier = Modifier.selectable(isShown, role = Role.RadioButton, onClick = onClick),
        title = repo.name,
        description = repo.path,
        icon = if (isShown) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
        end = {
            IconButton(onClick = onSettingsClick) {
                SimpleIcon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.repository_settings, repo.name),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

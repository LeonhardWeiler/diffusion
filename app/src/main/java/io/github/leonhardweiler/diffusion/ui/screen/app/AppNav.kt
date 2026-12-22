package io.github.leonhardweiler.diffusion.ui.screen.app

import androidx.compose.animation.ContentTransform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.helper.openFileWithAnotherApp
import io.github.leonhardweiler.diffusion.ui.navigation.NavHost
import io.github.leonhardweiler.diffusion.ui.navigation.rememberBackstack
import io.github.leonhardweiler.diffusion.ui.destination.AppDestination
import io.github.leonhardweiler.diffusion.ui.destination.SettingsDestination
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.EditScreen
import io.github.leonhardweiler.diffusion.ui.screen.app.grid.GridScreen
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.StreamScreen
import io.github.leonhardweiler.diffusion.ui.screen.settings.SettingsNav
import io.github.leonhardweiler.diffusion.ui.utils.crossFade
import io.github.leonhardweiler.diffusion.ui.utils.slide
import kotlinx.coroutines.async

@Composable
fun AppScreen(
    appDestination: AppDestination,
    onAddRepo: () -> Unit,
    onRepoChanged: () -> Unit,
) {
    val backstack = rememberBackstack(appDestination)
    val context = LocalContext.current
    val shared by MyApp.appModule.shared.collectAsState()

    val reminded by MyApp.appModule.reminded.collectAsState()

    LaunchedEffect(shared, reminded) {
        if (shared == null && reminded == null) return@LaunchedEffect

        if (backstack.entries.any { it is AppDestination.Stream }) {
            while (backstack.current !is AppDestination.Stream) backstack.pop()
        }

        val repoId = reminded?.repoId ?: return@LaunchedEffect
        if (repoId == MyApp.appModule.activeRepo.id) return@LaunchedEffect

        val isThere = MyApp.appModule.appScope.async { MyApp.appModule.repoManager.show(repoId) }.await()
        if (isThere) onRepoChanged() else MyApp.appModule.reminded.value = null
    }

    NavHost(
        backstack = backstack,
        transition = ::appTransition,
    ) {
        val openSettings = {
            backstack.navigate(AppDestination.Settings(SettingsDestination.Main))
        }
        val openEditor = { relativePath: String ->
            backstack.navigate(AppDestination.Edit(relativePath))
        }

        when (it) {
            is AppDestination.Stream -> StreamScreen(
                onSettingsClick = openSettings,
                onBrowseClick = { backstack.navigate(AppDestination.Grid) },
                onEditClick = openEditor,
            )

            is AppDestination.Grid -> GridScreen(
                onSettingsClick = openSettings,
                onEditClick = openEditor,
            )

            is AppDestination.Edit -> EditScreen(
                relativePath = it.relativePath,
                onFinished = {
                    backstack.pop()
                },
                onOpen = { entry ->
                    if (entry.isNote) openEditor(entry.relativePath)
                    else openFileWithAnotherApp(context, "${MyApp.appModule.activeRepo.path}/${entry.relativePath}")
                },
            )

            is AppDestination.Settings -> SettingsNav(
                onBackClick = { backstack.pop() },
                destination = it.settingsDestination,
                onAddRepo = onAddRepo,
                onRepoChanged = onRepoChanged,
            )
        }
    }
}

private fun appTransition(
    from: AppDestination,
    to: AppDestination,
    wentBack: Boolean,
): ContentTransform = when {
    from is AppDestination.Settings || to is AppDestination.Settings -> slide(backWard = wentBack)
    else -> crossFade()
}


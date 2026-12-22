package io.github.leonhardweiler.diffusion.ui.screen.app.grid

import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.index.NoteFolder
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import io.github.leonhardweiler.diffusion.ui.viewmodel.GridViewModel
import io.github.leonhardweiler.diffusion.ui.viewmodel.viewModelFactory
import io.github.leonhardweiler.diffusion.helper.getParentPath
import kotlinx.coroutines.flow.drop

internal val topBarHeight = 80.dp

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun GridScreen(
    onSettingsClick: () -> Unit,
    onEditClick: (Note) -> Unit,
) {
    var savedFolder by rememberSaveable { mutableStateOf("") }
    val vm: GridViewModel = viewModel(factory = viewModelFactory { GridViewModel(savedFolder) })

    val selectedNotes by vm.selectedNotes.collectAsState()
    val selectedFolders by vm.selectedFolders.collectAsState()
    val selectionSize by vm.selectionSize.collectAsState()
    val currentFolderPath by vm.currentNoteFolderRelativePath.collectAsState()

    LaunchedEffect(currentFolderPath) { savedFolder = currentFolderPath }

    if (selectionSize > 0) {
        BackHandler {
            vm.unselectAll()
        }
    } else if (currentFolderPath.isNotEmpty()) {
        BackHandler {
            vm.openFolder(getParentPath(currentFolderPath))
        }
    }

    // not ON_START, which also fires on the way back from the editor
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        vm.resort()
    }

    val searchFocusRequester = remember { FocusRequester() }

    var topBarPx by rememberSaveable { mutableIntStateOf(0) }
    val topSpacerHeight = with(LocalDensity.current) { topBarPx.toDp() }

    Scaffold(
        contentWindowInsets = WindowInsets.safeContent,
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (selectionSize == 0) {
                FloatingActionButtons(vm = vm)
            }
        }) { padding ->

        val nestedScrollConnection = rememberNestedScrollConnection()

        GridView(
            vm = vm,
            topSpacerHeight = topSpacerHeight,
            onEditClick = onEditClick,
            selectedNotes = selectedNotes,
            selectedFolders = selectedFolders,
            nestedScrollConnection = nestedScrollConnection,
            padding = padding,
        )

        TopBar(
            modifier = Modifier.onSizeChanged { size ->
                if (selectionSize == 0) topBarPx = size.height
            },
            selectionSize = selectionSize,
            selectedFolderCount = selectedFolders.size,
            onSettingsClick = onSettingsClick,
            searchFocusRequester = searchFocusRequester,
            padding = padding,
            query = vm.query,
            clearQuery = vm::clearQuery,
            search = vm::search,
            syncState = vm.syncState.collectAsState().value,
            hasLocalChanges = vm.hasLocalChanges.collectAsState().value,
            onSyncClick = vm::syncWithRemote,
            unselectAll = vm::unselectAll,
            selectAll = vm::selectAll,
            deleteSelection = vm::deleteSelection,
        )
    }
}

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalComposeUiApi::class
)
@Composable
private fun GridView(
    vm: GridViewModel,
    nestedScrollConnection: NestedScrollConnection,
    onEditClick: (Note) -> Unit,
    selectedNotes: List<NoteHeader>,
    selectedFolders: List<NoteFolder>,
    topSpacerHeight: Dp,
    padding: PaddingValues,
) {
    val gridItems by vm.gridItems.collectAsState()
    val query = vm.query.collectAsState()

    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        vm.query.drop(1).collect { listState.scrollToItem(index = 0) }
    }

    NoteListView(
        gridItems = gridItems,
        topSpacerHeight = topSpacerHeight,
        listState = listState,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection),
        selectedNotes = selectedNotes,
        selectedFolders = selectedFolders,
        onEditClick = onEditClick,
        onFolderClick = vm::openFolder,
        onFolderDelete = vm::deleteFolder,
        isSearching = query.value.isNotEmpty(),
        vm = vm,
    )
}

@Composable
private fun rememberNestedScrollConnection(): NestedScrollConnection {
    val keyboardController = LocalSoftwareKeyboardController.current

    return remember {
        var shouldBlock = false

        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!shouldBlock) keyboardController?.hide()
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                shouldBlock = true
                return super.onPreFling(available)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                shouldBlock = false
                return super.onPostFling(consumed, available)
            }
        }
    }
}

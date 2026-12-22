package io.github.leonhardweiler.diffusion.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.platform.NodeFs
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.index.NoteFolder
import io.github.leonhardweiler.diffusion.data.index.LIMIT_FILE_SIZE
import io.github.leonhardweiler.diffusion.data.index.foldersIn
import io.github.leonhardweiler.diffusion.data.index.search
import io.github.leonhardweiler.diffusion.data.index.sortDatesNow
import io.github.leonhardweiler.diffusion.helper.NameValidation
import io.github.leonhardweiler.diffusion.helper.PathProblem
import io.github.leonhardweiler.diffusion.helper.ResolvedPath
import io.github.leonhardweiler.diffusion.helper.describe
import io.github.leonhardweiler.diffusion.helper.keepExtension
import io.github.leonhardweiler.diffusion.helper.resolveRepoPath
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.manager.StorageManager
import io.github.leonhardweiler.diffusion.ui.model.GridItem
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import io.github.leonhardweiler.diffusion.ui.model.without
import io.github.leonhardweiler.diffusion.helper.getParentPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GridViewModel(startFolder: String) : ViewModel() {
    companion object {
        private const val TAG = "GridViewModel"
    }

    private val repo: RepoSession = MyApp.appModule.activeRepo

    private val storageManager: StorageManager = repo.storageManager
    private val appScope = MyApp.appModule.appScope

    private val repoPath: String = repo.path
    private val index = repo.noteIndex
    val uiHelper = MyApp.appModule.uiHelper

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    val syncState = storageManager.syncState

    val hasLocalChanges = storageManager.hasLocalChanges

    fun syncWithRemote() {
        storageManager.announceSyncStart()

        appScope.launch {
            storageManager.syncWithRemote()
        }
    }

    private val _currentNoteFolderRelativePath = MutableStateFlow(startFolder)
    val currentNoteFolderRelativePath: StateFlow<String>
        get() = _currentNoteFolderRelativePath.asStateFlow()

    private val _selectedNotes: MutableStateFlow<List<NoteHeader>> =
        MutableStateFlow(emptyList())

    val selectedNotes: StateFlow<List<NoteHeader>>
        get() = _selectedNotes.asStateFlow()

    private val _selectedFolders: MutableStateFlow<List<NoteFolder>> =
        MutableStateFlow(emptyList())

    val selectedFolders: StateFlow<List<NoteFolder>>
        get() = _selectedFolders.asStateFlow()

    val selectionSize: StateFlow<Int> =
        combine(selectedNotes, selectedFolders) { notes, folders -> notes.size + folders.size }
            .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val _sortDates: MutableStateFlow<Map<Int, Long>> = MutableStateFlow(emptyMap())

    init {
        Log.d(TAG, "init")

        viewModelScope.launch {
            index.state
                .map { it.reads }
                .distinctUntilChanged()
                .collect { resort() }
        }
    }

    /** Only where nobody sees the rows move. */
    fun resort() {
        _sortDates.value = index.state.value.sortDatesNow()
    }

    fun search(query: String) {
        if (query.isEmpty() != _query.value.isEmpty()) resort()

        _query.value = query
    }

    fun clearQuery() = search("")

    fun openFolder(relativePath: String) {
        resort()

        _currentNoteFolderRelativePath.value = relativePath
    }

    fun createNoteFolder(relativeParentPath: String, name: String): Boolean {
        val problem = when {
            name.isBlank() -> PathProblem.Empty
            else -> NameValidation.illegalCharacter(name)?.let {
                PathProblem.InvalidCharacter(it)
            }
        }

        if (problem != null) {
            uiHelper.makeToast(problem.describe(uiHelper))
            return false
        }

        val relativePath = "$relativeParentPath/$name"

        val noteFolder = NoteFolder.new(
            relativePath = relativePath
        )

        if (noteFolder.toFolderFs(repoPath).exist()) {
            uiHelper.makeToast(uiHelper.getString(R.string.error_folder_already_exist, name))
            return false
        }

        appScope.launch {
            storageManager.createNoteFolder(noteFolder)
        }

        return true
    }

    fun selectNote(note: NoteHeader, add: Boolean) {
        _selectedNotes.update { if (add) it + note else it.without(note) }
    }

    fun selectFolder(folder: NoteFolder, add: Boolean) {
        _selectedFolders.update { if (add) it + folder else it.without(folder) }
    }

    fun selectAll() = viewModelScope.launch {
        val folderPath = currentNoteFolderRelativePath.value
        val currentQuery = query.value

        val state = index.state.value

        _selectedNotes.value =
            withContext(Dispatchers.IO) { state.search(folderPath, currentQuery) }

        _selectedFolders.value =
            if (currentQuery.isEmpty()) {
                state.foldersIn(folderPath).map { it.noteFolder }
            } else {
                emptyList()
            }
    }

    fun unselectAll() {
        _selectedNotes.value = emptyList()
        _selectedFolders.value = emptyList()
    }

    fun deleteSelection() {
        appScope.launch {
            val folders = selectedFolders.value
            val notes = selectedNotes.value
            unselectAll()

            val insideDeletedFolder = folders.map { "${it.relativePath}/" }
            val paths = notes
                .map { it.relativePath }
                .filterNot { path -> insideDeletedFolder.any(path::startsWith) }

            if (folders.isNotEmpty()) storageManager.deleteNoteFolders(folders)
            if (paths.isNotEmpty()) storageManager.deleteNotes(paths)
        }
    }

    fun deleteNote(note: NoteHeader) {
        appScope.launch {
            storageManager.deleteNote(note.relativePath)
        }
    }

    fun openNote(note: NoteHeader, onLoaded: (Note) -> Unit) = viewModelScope.launch {
        val loaded = withContext(Dispatchers.IO) { index.loadNote(note.relativePath) }
        if (loaded == null) {
            uiHelper.makeToast(uiHelper.getString(R.string.error_note_not_found))
            return@launch
        }

        val size = withContext(Dispatchers.IO) {
            runCatching { NodeFs.File.fromPath(repoPath, note.relativePath).fileSize() }
                .getOrDefault(0L)
        }
        if (size > LIMIT_FILE_SIZE) {
            uiHelper.makeToast(uiHelper.getString(R.string.error_note_too_large, note.fileName))
            return@launch
        }

        onLoaded(loaded)
    }

    fun absolutePath(note: NoteHeader): String = "$repoPath/${note.relativePath}"

    private fun resolvedOrComplain(parentPath: String, typed: String): String? =
        when (val resolved = resolveRepoPath(parentPath, typed)) {
            is ResolvedPath.Ok -> resolved.relativePath
            is ResolvedPath.Bad -> {
                uiHelper.makeToast(resolved.problem.describe(uiHelper))
                null
            }
        }

    fun renameNote(note: NoteHeader, typed: String) {
        val target = resolvedOrComplain(
            getParentPath(note.relativePath),
            keepExtension(typed.trim(), note.extension())
        ) ?: return

        appScope.launch {
            val loaded = withContext(Dispatchers.IO) { index.loadNote(note.relativePath) }
            if (loaded == null) {
                uiHelper.makeToast(uiHelper.getString(R.string.error_note_not_found))
                return@launch
            }

            storageManager.renameNote(loaded, target)
        }
    }

    fun deleteFolder(noteFolder: NoteFolder) {
        appScope.launch {
            storageManager.deleteNoteFolder(noteFolder)
        }
    }

    fun renameFolder(noteFolder: NoteFolder, typed: String) {
        val target = resolvedOrComplain(getParentPath(noteFolder.relativePath), typed) ?: return

        appScope.launch {
            storageManager.renameNoteFolder(noteFolder, target)
        }
    }

    fun defaultNewNoteName(): String =
        query.value.let { if (NameValidation.check(it)) it else "" }

    fun createNote(typed: String): Boolean {
        val target =
            resolvedOrComplain(currentNoteFolderRelativePath.value, typed.trim()) ?: return false

        val note = Note.new(relativePath = target)

        if (note.parentPath.isNotEmpty() &&
            !NodeFs.Folder.fromPath(repoPath, note.parentPath).exist()
        ) {
            uiHelper.makeToast(uiHelper.getString(R.string.error_folder_not_found, note.parentPath))
            return false
        }

        if (note.toFileFs(repoPath).exist()) {
            uiHelper.makeToast(
                uiHelper.getString(R.string.error_file_already_exist, note.fileName)
            )
            return false
        }

        appScope.launch {
            storageManager.createNote(note)
        }

        return true
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val gridItems: StateFlow<List<GridItem>> =
        combine(
            index.state,
            currentNoteFolderRelativePath,
            query,
            _sortDates,
            ::ListInput,
        )
            .mapLatest { it.gridItems() }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

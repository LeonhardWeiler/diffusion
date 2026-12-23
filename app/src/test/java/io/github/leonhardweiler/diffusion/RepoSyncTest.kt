package io.github.leonhardweiler.diffusion

import android.content.Context
import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.repo.RepoStore
import io.github.leonhardweiler.diffusion.data.repo.SshKeyStore
import io.github.leonhardweiler.diffusion.helper.UiHelper
import io.github.leonhardweiler.diffusion.manager.ATTACHED
import io.github.leonhardweiler.diffusion.manager.RepoEnvironment
import io.github.leonhardweiler.diffusion.manager.RepoSession
import io.github.leonhardweiler.diffusion.manager.SyncState
import io.github.leonhardweiler.diffusion.manager.readEntries
import io.github.leonhardweiler.diffusion.manager.git.commitAll
import io.github.leonhardweiler.diffusion.manager.git.push
import io.github.leonhardweiler.diffusion.manager.git.setRemoteUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.errors.TransportException
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.transport.Transport
import org.eclipse.jgit.transport.TransportProtocol
import org.eclipse.jgit.transport.URIish
import java.io.File
import java.net.UnknownHostException
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RepoSyncTest : GitFixture() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val network = FlakyNetwork()
    private var online = true
    private var metered = false

    private lateinit var repo: RepoSession
    private val storage get() = repo.storageManager

    @BeforeTest
    fun plugIn() = Transport.register(network)

    @AfterTest
    fun unplug() {
        Transport.unregister(network)
        scope.cancel()
    }

    private fun syncTest(body: suspend TestScope.() -> Unit) = runTest {
        val context = FilesContext(File(root, "files"))
        val environment = RepoEnvironment(
            context = context,
            store = RepoStore(context),
            keyStore = SshKeyStore(context),
            uiHelper = SilentUi(context),
            appScope = scope,
            awaitOnline = { wifiOnly -> online && !(wifiOnly && metered) },
        )
        val url = "flaky://${remote.repository.directory.absolutePath}"
        setRemoteUrl(git, url)

        repo = RepoSession("id", git.repository.workTree.path, environment)
        repo.prefs.remoteUrl.update(url)
        assertTrue(repo.open())
        repo.startShowingItsNotes()

        body()

        repo.close()
    }

    private fun note(path: String, text: String) = Note(relativePath = path, content = text)

    private suspend fun write(path: String, text: String) = storage.updateNote(note(path, text), base = "")

    private fun fromTheOtherSide(path: String, text: String) {
        val other = workingRepo("there $path")
        pull(other)
        other.write(path, text)
        commitAll(other, author, "fallback")
        push(other, null)
        other.close()
    }

    private fun readOnTheOtherSide(path: String): String {
        val other = workingRepo("reader $path")
        pull(other)
        return other.read(path).also { other.close() }
    }

    @Test
    fun aSyncWaitsForTheWriteThatStartedBeforeIt() = syncTest {
        val typing = CompletableDeferred<Unit>()
        storage.startWrite {
            typing.await()
            write("note.md", "last word")
        }

        val sync = async { storage.syncWithRemote() }
        runCurrent()
        typing.complete(Unit)

        assertTrue(sync.await().isSuccess)
        assertIs<SyncState.Ok>(storage.syncState.value)
        assertFalse(storage.hasLocalChanges.value)
        assertEquals("last word", readOnTheOtherSide("note.md"))
    }

    @Test
    fun aNoteIsOpenedWithTheWriteThatStartedBeforeIt() = syncTest {
        write("note.md", "old")
        val typing = CompletableDeferred<Unit>()
        storage.startWrite {
            typing.await()
            storage.updateNote(note("note.md", "last word"), base = "old")
        }

        val opened = async(Dispatchers.Unconfined) { storage.openNote("note.md") }
        assertFalse(opened.isCompleted)
        typing.complete(Unit)

        assertEquals("last word", opened.await()?.content)
    }

    @Test
    fun messagesOfTheSameSecondGetAFileEach() = syncTest {
        val at = LocalDateTime.of(2026, 12, 22, 9, 5, 7)

        val paths = listOf("one", "two").map { storage.createMessage(it, at, tag = "home").getOrThrow() }

        assertEquals(listOf("one", "two"), paths.map { storage.openNote(it)?.content })
    }

    private val noon = LocalDateTime.of(2026, 12, 22, 12, 0)

    @Test
    fun filesGoOutWithTheirMessage() = syncTest {
        git.write("$ATTACHED/a.jpg", "a")
        git.write("$ATTACHED/b.md", "b")

        storage.createMessage("look", noon, tag = "home", listOf("a.jpg", "b.md")).getOrThrow()

        assertEquals(
            mapOf(
                "home/2026-12-22 12.00.00 a.jpg" to "a",
                "home/2026-12-22 12.00.00 b.md" to "b",
                "home/2026-12-22 12.00.00.md" to
                        "---\nfiles: 2026-12-22 12.00.00 a.jpg, 2026-12-22 12.00.00 b.md\n---\nlook",
            ),
            files(),
        )
    }

    @Test
    fun filesWithoutATextAreEntriesOfTheirOwn() = syncTest {
        git.write("$ATTACHED/a.jpg", "a")
        git.write("$ATTACHED/b.jpg", "b")

        storage.createMessage("", noon, tag = null, listOf("a.jpg", "b.jpg")).getOrThrow()

        assertEquals(mapOf("2026-12-22 12.00.00 a.jpg" to "a", "2026-12-22 12.00.00 b.jpg" to "b"), files())
    }

    @Test
    fun filesOfAMessageThatFailedStayAttached() = syncTest {
        git.write("$ATTACHED/a.jpg", "a")

        assertTrue(storage.createMessage("look", noon, tag = null, listOf("a.jpg", "gone.jpg")).isFailure)

        assertEquals("a", git.read("$ATTACHED/a.jpg"))
        assertEquals(emptyMap(), files())
    }

    @Test
    fun aTakenPhotoIsAttachedAlsoIfTheProcessEndedMeanwhile() = syncTest {
        fun attached() = repo.attachments.files.value.map { it.name }

        repo.attachments.newTaken("Photo.jpg").writeText("first")
        repo.attachments.load()
        assertEquals(listOf<String?>("Photo.jpg"), attached())

        repo.attachments.newTaken("Photo.jpg").writeText("second")
        repo.attachments.addTaken()
        assertEquals(listOf<String?>("Photo.jpg", "Photo 2.jpg"), attached())

        repo.attachments.newTaken("Photo.jpg").writeText("")
        repo.attachments.addTaken()
        assertEquals(2, attached().size)
        assertEquals("second", File(repo.attachments.pathOf("Photo 2.jpg")).readText())
    }

    @Test
    fun aTagThatIsMergedNeverReplacesAnotherNote() = syncTest {
        git.write("old/a.md", "a")
        git.write("old/b.md", "b")
        git.write("new/b.md", "another b")
        storage.rebuildIndex()

        val made = storage.moveNotes(mapOf("old/a.md" to "new/a.md", "old/b.md" to "new/b.md"))

        assertEquals(mapOf("old/a.md" to "new/a.md"), made)
        assertEquals(setOf("new/a.md", "old/b.md", "new/b.md"), repo.noteIndex.state.value.notes.keys)
        assertEquals(listOf("a", "b", "another b"), listOf("new/a.md", "old/b.md", "new/b.md").map { git.read(it) })
    }

    private fun files() = repo.noteIndex.state.value.notes.keys.associateWith { git.read(it) }

    @Test
    fun whatWasDeletedCanBePutBack() = syncTest {
        git.write("home/a.md", "a")
        git.write("b.jpg", "b")
        storage.rebuildIndex()
        val before = files()

        val binned = storage.binNotes(listOf("home/a.md", "b.jpg"))
        assertEquals(emptyMap(), files())
        storage.syncWithRemote()

        storage.putBack(binned)
        assertEquals(before, files())
    }

    @Test
    fun aMergeTakesTheLinksAlongAndItsUndoKeepsWhatWasTypedSince() = syncTest {
        git.write("2026-12-20.md", "first")
        git.write("home/2026-12-21.md", "second")
        git.write("2026-12-22.md", "see [[2026-12-21.md|second]]")
        git.write("2026-12-23.md", "too [[2026-12-21.md|second]]")
        storage.rebuildIndex()
        val before = files()
        val entries = repo.readEntries(repo.noteIndex.state.value).last()
        val parts = entries.filter { it.text in listOf("first", "second") }.asReversed()

        val merge = storage.mergeNotes(parts, entries).getOrThrow()

        assertEquals("home/2026-12-20.md", merge.relativePath)
        assertEquals(
            mapOf(
                "home/2026-12-20.md" to "first\n\nsecond",
                "2026-12-22.md" to "see [[2026-12-20.md|second]]",
                "2026-12-23.md" to "too [[2026-12-20.md|second]]",
            ),
            files(),
        )

        storage.changeNote("2026-12-22.md") { "$it typed" }
        storage.undoMerge(merge)

        assertEquals(before + ("2026-12-22.md" to "see [[2026-12-20.md|second]] typed"), files())
    }

    @Test
    fun whatWasPulledIsInTheList() = syncTest {
        fromTheOtherSide("folder/new.md", "news")

        storage.syncWithRemote()

        assertTrue("folder/new.md" in repo.noteIndex.state.value.notes)
    }

    @Test
    fun oneConnectionIsEnoughUnlessBothSidesWrote() = syncTest {
        suspend fun connections(): Int {
            val before = network.attempts
            storage.syncWithRemote()
            assertIs<SyncState.Ok>(storage.syncState.value)
            return network.attempts - before
        }

        write("mine.md", "mine")
        assertEquals(1, connections())
        assertEquals("mine", readOnTheOtherSide("mine.md"))
        assertEquals(1, connections())

        fromTheOtherSide("theirs.md", "theirs")
        assertEquals(1, connections())

        fromTheOtherSide("more.md", "theirs")
        write("last.md", "more")
        assertEquals(3, connections())
        assertEquals("theirs", git.read("more.md"))
        assertEquals("more", readOnTheOtherSide("last.md"))
    }

    @Test
    fun aPullWithoutNetworkIsTriedOnceMore() = syncTest {
        fromTheOtherSide("new.md", "news")
        network.failures = 1

        storage.syncWithRemote(announceErrors = false)

        assertIs<SyncState.Ok>(storage.syncState.value)
        assertEquals("news", git.read("new.md"))
    }

    @Test
    fun aNetworkThatStaysAwayIsAnErrorOnlyWhenAskedFor() = syncTest {
        write("note.md", "text")
        network.failures = Int.MAX_VALUE

        storage.syncWithRemote(announceErrors = false)

        assertEquals(2, network.attempts)
        assertIs<SyncState.Idle>(storage.syncState.value)
        assertTrue(storage.hasLocalChanges.value)

        storage.syncWithRemote(announceErrors = true)

        assertIs<SyncState.Error>(storage.syncState.value)
    }

    @Test
    fun offlineTheNotesAreCommittedAndNothingIsAskedOfTheRemote() = syncTest {
        online = false
        write("note.md", "text")

        storage.syncWithRemote(announceErrors = false)

        assertEquals(0, network.attempts)
        assertTrue(git.status().call().isClean)
        assertTrue(storage.hasLocalChanges.value)

        online = true
        storage.syncWithRemote(announceErrors = false)

        assertEquals("text", readOnTheOtherSide("note.md"))
    }

    @Test
    fun onMobileDataOnlyTheCloudButtonSyncs() = syncTest {
        metered = true
        repo.prefs.syncOnlyOnWifi.update(true)
        write("note.md", "text")

        storage.syncWithRemote(announceErrors = false)

        assertEquals(0, network.attempts)
        assertTrue(storage.hasLocalChanges.value)

        storage.syncWithRemote(announceErrors = true)

        assertEquals("text", readOnTheOtherSide("note.md"))
    }

    @Test
    fun aNoteWrittenDuringTheFetchIsMergedWithWhatCameIn() = syncTest {
        fromTheOtherSide("note.md", "theirs")
        network.whileConnecting = { write("note.md", "mine") }

        storage.syncWithRemote()

        assertIs<SyncState.Error>(storage.syncState.value)
        assertContains(git.read("note.md"), "mine")
        assertContains(git.read("note.md"), "theirs")
    }

    @Test
    fun aNoteWrittenDuringThePushKeepsTheDotAndGoesOutNextTime() = syncTest {
        write("first.md", "first")
        network.whileConnecting = {
            if (network.attempts == 1) write("second.md", "second")
        }

        storage.syncWithRemote()

        assertIs<SyncState.Ok>(storage.syncState.value)
        assertTrue(storage.hasLocalChanges.value)

        storage.syncWithRemote()

        assertFalse(storage.hasLocalChanges.value)
        assertEquals("second", readOnTheOtherSide("second.md"))
    }

    @Test
    fun aConflictKeepsBothTextsAndIsNotPushed() = syncTest {
        write("note.md", "mine")
        fromTheOtherSide("note.md", "theirs")

        storage.syncWithRemote()

        assertIs<SyncState.Error>(storage.syncState.value)
        assertContains(git.read("note.md"), "mine")
        assertContains(git.read("note.md"), "theirs")
        assertEquals("theirs", readOnTheOtherSide("note.md"))
        assertTrue(storage.hasLocalChanges.value)
    }

    @Test
    fun aFailedWriteKeepsTheOldTextAndSaysSo() = syncTest {
        write("note.md", "old")
        git.write(".git/diffusion-write/in the way", "")

        assertTrue(storage.updateNote(note("note.md", "new"), base = "old").isFailure)

        assertEquals("old", git.read("note.md"))
    }

    @Test
    fun typingOnKeepsWhatASyncBroughtIn() = syncTest {
        val opened = "title\n\nlast\n"
        write("note.md", opened)
        git.write("note.md", "title\n\nlast\ntheirs\n")

        val stored = storage.updateNote(note("note.md", "my title\n\nlast\n"), base = opened)

        assertEquals("my title\n\nlast\ntheirs\n", git.read("note.md"))
        assertEquals("my title\n\nlast\ntheirs\n", stored.getOrThrow().content)
    }

    @Test
    fun anUntouchedOpenNoteTakesOverTheFileAndWritesNothing() = syncTest {
        write("note.md", "old")
        write("gone.md", "old")
        storage.syncWithRemote()
        git.write("note.md", "theirs")
        git.file("gone.md").delete()

        assertEquals("theirs", storage.updateNote(note("note.md", "old"), base = "old").getOrThrow().content)
        assertEquals("old", storage.updateNote(note("gone.md", "old"), base = "old").getOrThrow().content)

        assertEquals("theirs", git.read("note.md"))
        assertFalse(git.file("gone.md").exists())
    }

    @Test
    fun aNoteDeletedWhileTypingComesBack() = syncTest {
        write("note.md", "old")
        git.file("note.md").delete()

        storage.updateNote(note("note.md", "typed"), base = "old")

        assertEquals("typed", git.read("note.md"))
    }

    @Test
    fun aNoteThatCannotBeDeletedStaysInTheList() = syncTest {
        write("gone.md", "text")
        write("stays.md", "text")
        git.file("stays.md").delete()

        storage.binNotes(listOf("gone.md", "stays.md"))

        assertFalse("gone.md" in repo.noteIndex.state.value.notes)
        assertTrue("stays.md" in repo.noteIndex.state.value.notes)
    }
}

private class SilentUi(context: Context) : UiHelper(context) {
    override fun makeToast(text: String?, duration: Int) = Unit
    override fun getString(resId: Int) = "$resId"
    override fun getString(resId: Int, vararg formatArgs: Any?) = "$resId ${formatArgs.toList()}"
}

/** `flaky:///path` is the repository at that path behind a network that can be gone. */
private class FlakyNetwork : TransportProtocol() {
    var failures = 0
    var attempts = 0
    var whileConnecting: suspend () -> Unit = {}

    override fun getName() = "flaky"

    override fun getSchemes() = setOf("flaky")

    override fun open(uri: URIish, local: Repository, remoteName: String?): Transport {
        attempts++
        runBlocking { whileConnecting() }
        if (failures > 0) {
            failures--
            throw TransportException(uri, "no network", UnknownHostException())
        }
        return Transport.open(local, URIish(uri.path))
    }
}

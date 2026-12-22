package io.github.leonhardweiler.diffusion

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.leonhardweiler.diffusion.data.repo.KeyVault
import io.github.leonhardweiler.diffusion.data.repo.SshKeyStore
import io.github.leonhardweiler.diffusion.ui.model.Cred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SshKeyStoreTest {
    private val files = Files.createTempDirectory("diffusion-keys").toFile()
    private val file = File(files, "datastore/ssh_keys.preferences_pb")

    private var key: SecretKey? = newKey()
    private val vault = KeyVault { key ?: throw GeneralSecurityException() }
    private val store by lazy { SshKeyStore(FilesContext(files), vault) }

    private val cred = Cred.Ssh(publicKey = "public", privateKey = "private part", passphrase = "word")

    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun holdsPlainText() =
        file.readText(Charsets.ISO_8859_1).let { "private part" in it || "word" in it }

    @AfterTest
    fun tearDown() {
        files.deleteRecursively()
    }

    private suspend fun writtenByAnOlderVersion() {
        val job = Job()
        PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }.edit {
            it[stringPreferencesKey("sshKeyIds")] = "id"
            it[stringPreferencesKey("sshKey.id.public")] = cred.publicKey
            it[stringPreferencesKey("sshKey.id.private")] = cred.privateKey
            it[stringPreferencesKey("sshKey.id.passphrase")] = cred.passphrase.orEmpty()
        }
        job.cancelAndJoin()
        assertTrue(holdsPlainText())
    }

    @Test
    fun aKeyIsReadBackAndNotOnDisk() = runTest {
        val id = store.put(cred)

        assertEquals(cred, store.get(id)?.cred())
        assertFalse(holdsPlainText())
    }

    @Test
    fun aPlainKeyIsUsedBeforeAndAfterItIsSealed() = runTest {
        writtenByAnOlderVersion()
        assertEquals(cred, store.get("id")?.cred())

        store.sealPlainKeys()

        assertEquals(cred, store.get("id")?.cred())
        assertFalse(holdsPlainText())
    }

    @Test
    fun aPlainKeyStaysWhenItCannotBeSealed() = runTest {
        writtenByAnOlderVersion()
        key = null

        assertFailsWith<GeneralSecurityException> { store.sealPlainKeys() }

        assertEquals(cred, store.get("id")?.cred())
    }

    @Test
    fun aKeyThatCannotBeOpenedCanBeReplaced() = runTest {
        val id = store.put(cred)
        key = newKey()

        assertEquals("", store.get(id)?.privateKey)
        store.replace(id, cred)

        assertEquals(cred, store.get(id)?.cred())
    }

    @Test
    fun aKeyThatIsGoneCanBeReplaced() = runTest {
        store.replace("restored", cred)

        assertEquals(cred, store.get("restored")?.cred())
    }
}

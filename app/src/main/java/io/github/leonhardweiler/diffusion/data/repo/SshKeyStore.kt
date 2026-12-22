package io.github.leonhardweiler.diffusion.data.repo

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import io.github.leonhardweiler.diffusion.manager.PreferencesManager
import io.github.leonhardweiler.diffusion.manager.PreferencesManager.Companion.editor
import io.github.leonhardweiler.diffusion.ui.model.Cred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.util.UUID

data class StoredSshKey(
    val id: String,
    val publicKey: String,
    val privateKey: String,
    val passphrase: String?,
) {
    fun cred(): Cred.Ssh = Cred.Ssh(
        publicKey = publicKey,
        privateKey = privateKey,
        passphrase = passphrase?.ifEmpty { null },
    )
}

class SshKeyStore(
    context: Context,
    private val vault: KeyVault = KeyVault(),
) : PreferencesManager(context, "ssh_keys") {
    private val keyIds = stringPreference("sshKeyIds")

    private val perKey = mutableMapOf<String, KeyPrefs>()

    @Synchronized
    private fun prefsOf(id: String): KeyPrefs = perKey.getOrPut(id) { KeyPrefs(id) }

    private inner class KeyPrefs(val id: String) {
        val publicKey = stringPreference("sshKey.$id.public")
        val privateKey = stringPreference("sshKey.$id.sealedPrivate")
        val passphrase = stringPreference("sshKey.$id.sealedPassphrase")
        val plainPrivateKey = stringPreference("sshKey.$id.private")
        val plainPassphrase = stringPreference("sshKey.$id.passphrase")

        fun read(preferences: Preferences) = StoredSshKey(
            id = id,
            publicKey = publicKey.valueIn(preferences),
            privateKey = plainPrivateKey.valueIn(preferences)
                .ifEmpty { vault.open(privateKey.valueIn(preferences)) },
            passphrase = plainPassphrase.valueIn(preferences)
                .ifEmpty { vault.open(passphrase.valueIn(preferences)) }
                .ifEmpty { null },
        )
    }

    private fun idsIn(preferences: Preferences): List<String> =
        keyIds.valueIn(preferences).lineSequence().filter { it.isNotEmpty() }.toList()

    val keys: Flow<List<StoredSshKey>> = dataStore.data
        .map { preferences -> idsIn(preferences).map { prefsOf(it).read(preferences) } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun all(): List<StoredSshKey> = keys.first()

    suspend fun get(id: String): StoredSshKey? =
        if (id.isEmpty()) null else all().firstOrNull { it.id == id }

    suspend fun put(cred: Cred.Ssh): String {
        val current = all()
        val existing = current.firstOrNull { it.publicKey.trim() == cred.publicKey.trim() }

        val id = existing?.id ?: UUID.randomUUID().toString()
        val ids = if (existing == null) current.map { it.id } + id else current.map { it.id }

        write(id, cred, ids)
        return id
    }

    suspend fun replace(id: String, cred: Cred.Ssh) {
        write(id, cred, (all().map { it.id } + id).distinct())
    }

    private suspend fun write(id: String, cred: Cred.Ssh, ids: List<String>) {
        val prefs = prefsOf(id)
        dataStore.editor {
            prefs.publicKey.value = cred.publicKey
            prefs.privateKey.value = vault.seal(cred.privateKey)
            prefs.passphrase.value = vault.seal(cred.passphrase.orEmpty())
            prefs.plainPrivateKey.forget()
            prefs.plainPassphrase.forget()
            keyIds.value = ids.joinToString("\n")
        }
    }

    /** Keys of a version that stored them in plain text. */
    suspend fun sealPlainKeys() {
        dataStore.editor {
            keyIds.value.lineSequence().filter { it.isNotEmpty() }.map(::prefsOf)
                .filter { it.plainPrivateKey.value.isNotEmpty() }
                .forEach {
                    it.privateKey.value = vault.seal(it.plainPrivateKey.value)
                    it.passphrase.value = vault.seal(it.plainPassphrase.value)
                    it.plainPrivateKey.forget()
                    it.plainPassphrase.forget()
                }
        }
    }

    suspend fun remove(id: String) {
        val prefs = prefsOf(id)
        val kept = all().map { it.id }.filter { it != id }

        dataStore.editor {
            prefs.publicKey.forget()
            prefs.privateKey.forget()
            prefs.passphrase.forget()
            prefs.plainPrivateKey.forget()
            prefs.plainPassphrase.forget()
            keyIds.value = kept.joinToString("\n")
        }
    }
}

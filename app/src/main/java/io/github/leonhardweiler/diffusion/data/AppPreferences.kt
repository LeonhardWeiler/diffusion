package io.github.leonhardweiler.diffusion.data

import android.content.Context
import io.github.leonhardweiler.diffusion.data.index.RemindAt
import io.github.leonhardweiler.diffusion.manager.PreferencesManager
import io.github.leonhardweiler.diffusion.manager.PreferencesManager.Companion.editor
import io.github.leonhardweiler.diffusion.ui.model.Cred
import io.github.leonhardweiler.diffusion.ui.model.CredType
import io.github.leonhardweiler.diffusion.ui.theme.Theme

class AppPreferences(
    context: Context
) : PreferencesManager(context, "settings") {
    val theme = enumPreference("theme", Theme.SYSTEM)

    val remindOnDayBefore = enumPreference("remindOnDayBefore", OnDayBefore.EVENING)
    val remindBefore = enumPreference("remindBefore", Before.HOUR)

    suspend fun remindAt() = RemindAt(remindOnDayBefore.get().time, remindBefore.get().duration)

    /** In milliseconds. Every reminder up to then was shown. */
    val remindedUntil = longPreference("remindedUntil", 0)

    val askedForNotifications = booleanPreference("askedForNotifications", false)

    val isInit = booleanPreference("isInit", false)

    private val repoPath = stringPreference("repoPath")

    suspend fun repoPath(): String = repoPath.get()

    val remoteUrl = stringPreference("remoteUrl", "")

    private val credType = enumPreference("credType", CredType.None)

    val gitAuthorName = stringPreference("gitAuthorName", "")
    val gitAuthorEmail = stringPreference("gitAuthorEmail", "")

    private val publicKey = stringPreference("publicKey", "")
    private val privateKey = stringPreference("privateKey", "")
    private val passphrase = stringPreference("passphrase", "")

    suspend fun cred(): Cred? {
        return when (credType.get()) {
            CredType.None -> null

            CredType.Ssh -> Cred.Ssh(
                publicKey = this.publicKey.get(),
                privateKey = this.privateKey.get(),
                passphrase = this.passphrase.get().ifEmpty { null }
            )
        }
    }

    suspend fun forgetCred() = dataStore.editor {
        credType.forget()
        publicKey.forget()
        privateKey.forget()
        passphrase.forget()
    }

    val syncOnOpenAndClose = booleanPreference("syncOnOpenAndClose", true)
}

package io.github.leonhardweiler.diffusion.ui.destination

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

sealed interface Destination : Parcelable {
    @Parcelize
    data class Setup(val setupDestination: SetupDestination) : Destination

    @Parcelize
    data class App(val repoId: String, val appDestination: AppDestination) : Destination

    @Parcelize
    data class MissingPermission(val repoPath: String) : Destination
}

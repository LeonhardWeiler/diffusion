package io.github.leonhardweiler.diffusion.ui.destination

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

sealed interface AppDestination : Parcelable {
    @Parcelize
    data object Stream : AppDestination

    @Parcelize
    data object Grid : AppDestination

    @Parcelize
    data class Edit(val relativePath: String) : AppDestination

    @Parcelize
    data class Settings(val settingsDestination: SettingsDestination) : AppDestination
}

package com.openfit3.band.profile

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Observable identity of the currently active band profile for UI surfaces. */
object BandProfileState {
    private val _activeProfileId = MutableStateFlow<String?>(null)
    val activeProfileId: StateFlow<String?> = _activeProfileId.asStateFlow()

    fun publishActiveProfileId(profileId: String?) {
        _activeProfileId.value = profileId?.takeIf { it.isNotBlank() }
    }
}

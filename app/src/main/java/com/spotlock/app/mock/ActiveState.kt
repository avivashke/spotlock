package com.spotlock.app.mock

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Shared UI state for the running simulation. */
object ActiveState {
    var activeSpotId by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
}

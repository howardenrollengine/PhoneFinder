package com.example.phonefinder

import kotlinx.coroutines.flow.MutableStateFlow

/** Shared between the service and the UI (same process). */
object ListenerState {
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("Not listening")
    val lastHeard = MutableStateFlow("")
}

package com.hongtai.qimao

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One verified session per process, shared across Activity recreation. Never persist an unlock. */
internal class AppLockSession(initiallyEnabled: Boolean, private val onToggle: (Boolean) -> Unit) {
    var enabled by mutableStateOf(initiallyEnabled)
        private set
    var locked by mutableStateOf(initiallyEnabled)
        private set

    // A prompt started before the phone locked must not unlock the next session or disable the lock.
    class Request internal constructor(internal val cycle: Long, internal val enable: Boolean?)
    private var cycle = 0L
    fun request(enable: Boolean?) = Request(cycle, enable)

    fun observeKeyguard(showing: Boolean, dismissed: Boolean = false) {
        if (!showing && !dismissed) return
        cycle++
        locked = enabled
    }

    fun authenticated(request: Request) {
        if (request.cycle != cycle) return
        cycle++
        val enable = request.enable
        if (enable != null && enable != enabled) {
            onToggle(enable)
            enabled = enable
        }
        locked = false
    }
}

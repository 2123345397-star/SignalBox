package com.signalbox.app.reminder

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class ReminderRefresh(
    private val scope: CoroutineScope,
    private val refresh: suspend (Boolean) -> Unit
) {
    private var pending: Job? = null

    @Synchronized
    fun request() {
        pending?.cancel()
        pending = scope.launch {
            delay(350)
            synchronized(this@ReminderRefresh) {
                if (pending !== coroutineContext[Job]) return@launch
                // A newer request may cancel the wait, but must let active alarm replacement finish.
                pending = null
            }
            refresh(false)
        }
    }

    suspend fun now(force: Boolean) {
        synchronized(this) {
            pending?.cancel()
            pending = null
        }
        refresh(force)
    }
}

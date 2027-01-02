package org.academy.api.client.gui.state

import org.academy.api.client.gui.widget.Widget

fun <T> Widget.bindState(state: UiState<T>, writer: Widget.(T) -> Unit): () -> Unit {
    var delivered = -1L
    var registration = 0L
    var disposed = false
    var unsubscribe: (() -> Unit)? = null

    fun readLatest() {
        if (delivered == state.version) return
        delivered = state.version
        writer(state.value)
    }

    fun disconnect() {
        registration++
        unsubscribe?.invoke()
        unsubscribe = null
    }

    val detach = ::disconnect
    fun connect() {
        if (disposed || unsubscribe != null || !isAttached()) return
        val current = ++registration
        unsubscribe = state.observe({
            if (current == registration && isAttached()) readLatest()
        }, fireImmediately = false)
        addOnDetach(detach)
        readLatest()
    }

    val remove = addOnAttach(::connect)
    if (isAttached()) connect() else readLatest()
    return {
        disposed = true
        remove()
        removeOnDetach(detach)
        disconnect()
    }
}

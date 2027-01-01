package org.academy.api.client.gui.frame

internal object UiClock {
    private val instant = ScopedValue.newInstance<Long>()

    fun nanos(): Long = if (instant.isBound) instant.get() else System.nanoTime()

    fun millis(): Long = nanos() / 1_000_000L

    fun at(nanos: Long, action: () -> Unit) {
        ScopedValue.where(instant, nanos).run(action)
    }
}

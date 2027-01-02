package org.academy.api.client.gui.frame

import org.academy.api.common.util.ScopedBinding
internal object UiClock {
    private val instant = ScopedBinding.newInstance<Long>()

    fun nanos(): Long = if (instant.isBound) instant.get() else System.nanoTime()

    fun millis(): Long = nanos() / 1_000_000L

    fun at(nanos: Long, action: () -> Unit) {
        ScopedBinding.where(instant, nanos).run(action)
    }
}

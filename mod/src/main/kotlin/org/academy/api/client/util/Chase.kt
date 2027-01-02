package org.academy.api.client.util

import kotlin.math.exp
import org.academy.api.client.gui.frame.UiClock

object Chase {
    const val TIME_CONSTANT_MS: Float = 100f

    private const val NANOS_PER_MS: Float = 1_000_000f

    private var lastNanos: Long = Long.MIN_VALUE
    private var frameDeltaMs: Float = 0f

    fun tick() {
        val now = UiClock.nanos()
        frameDeltaMs = if (lastNanos == Long.MIN_VALUE) 0f else (now - lastNanos) / NANOS_PER_MS
        lastNanos = now
    }

    internal fun reset() {
        lastNanos = Long.MIN_VALUE
        frameDeltaMs = 0f
    }

    fun deltaMillis(): Float = frameDeltaMs

    fun factor(dtMs: Float): Float = factor(dtMs, TIME_CONSTANT_MS)

    fun factor(dtMs: Float, timeConstantMs: Float): Float =
        if (dtMs <= 0f || timeConstantMs <= 0f) 0f else 1f - exp(-dtMs / timeConstantMs)

    fun approach(current: Float, target: Float): Float =
        approach(current, target, frameDeltaMs, TIME_CONSTANT_MS)

    fun approach(current: Float, target: Float, dtMs: Float): Float =
        approach(current, target, dtMs, TIME_CONSTANT_MS)

    fun approach(current: Float, target: Float, dtMs: Float, timeConstantMs: Float): Float =
        current + (target - current) * factor(dtMs, timeConstantMs)
}

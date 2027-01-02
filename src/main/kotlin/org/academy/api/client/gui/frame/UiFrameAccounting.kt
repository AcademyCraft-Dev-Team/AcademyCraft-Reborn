package org.academy.api.client.gui.frame

internal class UiFrameAccounting {
    enum class Outcome { CONSUMED, REPLACED, STALE, FAILED, DISCARDED }

    data class Snapshot(
        val published: Int,
        val consumed: Int,
        val replaced: Int,
        val stale: Int,
        val failed: Int,
        val discarded: Int
    ) {
        val settled: Int
            get() = consumed + replaced + stale + failed + discarded

        val outstanding: Int
            get() = published - settled
    }

    private var published = 0
    private var consumed = 0
    private var replaced = 0
    private var stale = 0
    private var failed = 0
    private var discarded = 0

    @Synchronized
    fun publish() {
        published++
    }

    inline fun submit(action: () -> Outcome): Outcome {
        var outcome = Outcome.FAILED
        try {
            outcome = action()
            return outcome
        } finally {
            settle(outcome)
        }
    }

    @Synchronized
    fun settle(outcome: Outcome) {
        when (outcome) {
            Outcome.CONSUMED -> consumed++
            Outcome.REPLACED -> replaced++
            Outcome.STALE -> stale++
            Outcome.FAILED -> failed++
            Outcome.DISCARDED -> discarded++
        }
    }

    @Synchronized
    fun snapshot() = Snapshot(published, consumed, replaced, stale, failed, discarded)
}

package org.academy.api.client.gui.frame

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class UiFrameAccountingTest {
    @Test
    fun `replacement discard and stale outcomes balance the frame ledger`() {
        val accounting = UiFrameAccounting()
        accounting.publish()
        accounting.publish()
        accounting.settle(UiFrameAccounting.Outcome.REPLACED)
        accounting.settle(UiFrameAccounting.Outcome.DISCARDED)
        accounting.publish()
        accounting.settle(UiFrameAccounting.Outcome.STALE)
        accounting.publish()
        accounting.settle(UiFrameAccounting.Outcome.CONSUMED)

        assertEquals(
            UiFrameAccounting.Snapshot(4, 1, 1, 1, 0, 1),
            accounting.snapshot()
        )
        assertEquals(0, accounting.snapshot().outstanding)
    }
}

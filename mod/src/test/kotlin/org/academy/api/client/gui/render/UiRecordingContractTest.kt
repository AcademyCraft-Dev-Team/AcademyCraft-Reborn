package org.academy.api.client.gui.render

import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UiRecordingContractTest {
    private fun recording(
        frameId: Long = 7L,
        rootGeneration: Long = 3L,
        targetGeneration: Long = 0L,
        resourceGeneration: Long = 0L,
        width: Int = 100,
        height: Int = 50
    ) = UiRecording(
        Canvas(viewport = RenderViewport(width, height, 100f, 50f)), 1f, frameId, "screen", "root",
        rootGeneration, targetGeneration, resourceGeneration
    )

    @Test
    fun `same size target replacement rejects the old recording`() {
        val contract = UiRecordingContract()
        val firstTarget = Any()
        val secondTarget = Any()
        contract.setActiveRootGeneration(3L)
        assertEquals(UiRecordingContract.TargetBinding.FIRST, contract.bindTarget(firstTarget))

        val old = recording()
        assertTrue(contract.accepts(old, 7L, 100, 50, false))

        assertEquals(UiRecordingContract.TargetBinding.REPLACED, contract.bindTarget(secondTarget))
        assertFalse(contract.accepts(old, 7L, 100, 50, false))

        val current = recording(targetGeneration = contract.currentTargetGeneration)
        assertTrue(contract.accepts(current, 7L, 100, 50, false))
    }

    @Test
    fun `current transient target replacement can consume only the current frame`() {
        val contract = UiRecordingContract()
        contract.setActiveRootGeneration(3L)
        contract.bindTarget(Any())
        val oldFrame = recording(frameId = 6L)
        val currentFrame = recording(frameId = 7L)

        contract.bindTarget(Any())
        assertFalse(contract.accepts(oldFrame, 7L, 100, 50, true))
        assertTrue(contract.accepts(currentFrame, 7L, 100, 50, true))
    }

    @Test
    fun `root resource frame and dimensions remain hard boundaries`() {
        val contract = UiRecordingContract()
        contract.setActiveRootGeneration(3L)
        contract.bindTarget(Any())
        val current = recording()

        assertFalse(contract.accepts(recording(frameId = 6L), 7L, 100, 50, false))
        assertFalse(contract.accepts(recording(rootGeneration = 4L), 7L, 100, 50, false))
        assertFalse(contract.accepts(recording(resourceGeneration = 1L), 7L, 100, 50, false))
        assertFalse(contract.accepts(recording(width = 200), 7L, 100, 50, false))
        assertFalse(contract.accepts(recording(height = 200), 7L, 100, 50, false))
        assertTrue(contract.accepts(current, 7L, 100, 50, false))
    }

    @Test
    fun `an unavailable screen attachment cannot leave a referenced output displaying old pixels`() {
        val contract = UiRecordingContract()
        contract.setActiveRootGeneration(3L)
        val target = Any()
        var clears = 0
        fun submit(packet: UiRecording?, draw: () -> Boolean) =
            contract.submit(packet, target, 7, 100, 50, true, { clears++ }) { draw() }
        assertEquals(UploadResult.EMPTY, submit(null) { error("no draw") })
        assertThrows<IllegalStateException> { submit(recording()) { error("allocate above") } }
        assertEquals(UploadResult.FAILED, submit(recording()) { false })
        assertEquals(3, clears)
        assertEquals(UploadResult.CONSUMED, submit(recording()) { true })
        assertEquals(3, clears)
    }

    @Test
    fun `new target consumes its first frame and failures clear only independent outputs`() {
        val contract = UiRecordingContract()
        contract.setActiveRootGeneration(3)
        contract.bindTarget(Any())
        val accounting = UiFrameAccounting()
        val events = mutableListOf<String>()
        fun upload(packet: UiRecording, clear: Boolean = true, draw: () -> Boolean) {
            accounting.publish()
            accounting.submit {
                val result = contract.submit(packet, Any(), 7, 100, 50, clear, { events += "clear" }) {
                    draw()
                }
                when (result) {
                    UploadResult.CONSUMED -> UiFrameAccounting.Outcome.CONSUMED
                    UploadResult.STALE -> UiFrameAccounting.Outcome.STALE
                    UploadResult.FAILED -> UiFrameAccounting.Outcome.FAILED
                    UploadResult.EMPTY -> error("missing packet")
                }
            }
        }
        upload(recording()) { events.add("draw") }
        upload(recording()) { error("two generations old") }
        upload(recording(frameId = 6, targetGeneration = 2)) { error("previous frame") }
        assertThrows<IllegalStateException> {
            upload(recording(targetGeneration = 3)) {
                events += "partial"
                error("second draw")
            }
        }
        upload(recording(targetGeneration = 4), false) { false }
        upload(recording(targetGeneration = 5)) { events.add("next") }
        assertEquals(listOf("draw", "clear", "clear", "partial", "clear", "next"), events)
        assertEquals(UiFrameAccounting.Snapshot(6, 2, 0, 2, 2, 0), accounting.snapshot())
    }

    @Test
    fun `invalidation during a cached draw rejects the old output and allows the next frame`() {
        for (change in listOf("target", "root", "resources")) {
            val contract = UiRecordingContract()
            val target = Any()
            contract.setActiveRootGeneration(3)
            val packet = recording()
            val command = FillRectDrawCommand(1f, 1f, 1f, 1f, 1f, 1f)
            val commands = Canvas().apply { submit(command) }.commands.toList()
            fun plan() = BatchProcessor.prepare(
                commands,
                packet.regions,
                RenderMode.NORMAL,
                packet.viewport,
                BatchProcessor.PlanningOptions(),
                contract.planCache
            )

            val previous = plan()
            var pixel = 0
            val result = contract.submit(packet, target, 7, 100, 50, true, { pixel = 0 }) {
                assertTrue(previous === plan())
                pixel = 1
                when (change) {
                    "target" -> contract.invalidateTarget()
                    "root" -> contract.invalidateRoot()
                    else -> contract.invalidateResources()
                }
                true
            }
            assertEquals(UploadResult.STALE, result, change)
            assertEquals(0, pixel, change)
            contract.setActiveRootGeneration(4)
            val next = recording(8, 4, contract.currentTargetGeneration, contract.currentResourceGeneration)
            assertEquals(UploadResult.CONSUMED, contract.submit(next, target, 8, 100, 50, true, {}) {
                pixel = 2
                true
            })
            assertEquals(2, pixel)
        }
    }
}

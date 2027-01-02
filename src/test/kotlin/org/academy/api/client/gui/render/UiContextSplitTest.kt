package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal fun planSegments(commands: List<SubmittedCommand>, regions: List<BlurRegion>) =
    BatchProcessor.prepare(
        commands,
        regions,
        RenderMode.NORMAL,
        RenderViewport.UNBOUNDED,
        BatchProcessor.PlanningOptions()
    )

internal val BatchProcessor.Segment.indices get() = batches.flatMap { batch -> batch.ops.map { it.commandIndex } }

class UiContextSplitTest {

    private fun command(commandIndex: Int): SubmittedCommand {
        val pose = PoseStack().last()
        return SubmittedCommand(
            FillRectDrawCommand(1f, 1f, 1f, 1f, 1f, 1f),
            pose,
            null,
            commandIndex = commandIndex
        )
    }

    @Test
    fun `commands below the first blur index go to the first segment`() {
        val commands = listOf(command(0), command(1), command(2), command(3), command(4))
        val regions = listOf(BlurRegion(0f, 0f, 50f, 50f, 8f, commandIndex = 3))

        val segments = planSegments(commands, regions)

        assertEquals(3, segments.size)
        assertEquals(listOf(0, 1, 2), segments[0].indices)
        assertEquals(regions, segments[1].regions)
        assertEquals(listOf(3, 4), segments[2].indices)
    }

    @Test
    fun `skipped item draws do not move the overlay behind the blur`() {
        val commands = listOf(command(0), command(3), command(4))
        val regions = listOf(BlurRegion(0f, 0f, 50f, 50f, 8f, commandIndex = 3))

        val segments = planSegments(commands, regions)

        assertEquals(3, segments.size)
        assertEquals(listOf(0), segments[0].indices)
        assertEquals(regions, segments[1].regions)
        assertEquals(listOf(3, 4), segments[2].indices)
    }

    @Test
    fun `blur at the very beginning leaves no commands before it`() {
        val commands = listOf(command(0), command(1), command(2))
        val regions = listOf(BlurRegion(0f, 0f, 50f, 50f, 8f, commandIndex = 0))

        val segments = planSegments(commands, regions)

        assertTrue(segments[0].batches.isEmpty())
        assertEquals(regions, segments[0].regions)
        assertEquals(listOf(0, 1, 2), segments.drop(1).flatMap { it.indices })
    }

    @Test
    fun `blur at the very end puts all commands before it`() {
        val commands = listOf(command(0), command(1), command(2))
        val regions = listOf(BlurRegion(0f, 0f, 50f, 50f, 8f, commandIndex = 3))

        val segments = planSegments(commands, regions)

        assertEquals(2, segments.size)
        assertEquals(listOf(0, 1, 2), segments[0].indices)
        assertTrue(segments[1].batches.isEmpty())
        assertEquals(regions, segments[1].regions)
    }

    @Test
    fun `multiple blur regions at different indices produce correct segments`() {
        val commands = listOf(command(0), command(1), command(2), command(3), command(4))
        val regions = listOf(
            BlurRegion(0f, 0f, 10f, 10f, 8f, commandIndex = 2),
            BlurRegion(0f, 0f, 20f, 20f, 12f, commandIndex = 4)
        )

        val segments = planSegments(commands, regions)

        assertEquals(5, segments.size)
        assertEquals(listOf(0, 1), segments[0].indices)
        assertEquals(regions[0], segments[1].regions.single())
        assertEquals(listOf(2, 3), segments[2].indices)
        assertEquals(regions[1], segments[3].regions.single())
        assertEquals(listOf(4), segments[4].indices)
    }

    @Test
    fun `blur regions at the same index are grouped into one segment`() {
        val commands = listOf(command(0), command(1), command(2))
        val regions = listOf(
            BlurRegion(0f, 0f, 10f, 10f, 8f, commandIndex = 1),
            BlurRegion(20f, 20f, 30f, 30f, 12f, commandIndex = 1)
        )

        val segments = planSegments(commands, regions)

        assertEquals(3, segments.size)
        assertEquals(listOf(0), segments[0].indices)
        assertEquals(regions, segments[1].regions)
        assertEquals(listOf(1, 2), segments[2].indices)
    }
}

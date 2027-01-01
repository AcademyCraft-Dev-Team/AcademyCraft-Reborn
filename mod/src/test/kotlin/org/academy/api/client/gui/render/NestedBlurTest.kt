package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NestedBlurTest {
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
    fun `two blur regions at different indices produce correct segments`() {
        val commands = listOf(
            command(0), command(1), command(2),
            command(3), command(4), command(5),
            command(6), command(7)
        )
        val regions = listOf(
            BlurRegion(0f, 0f, 100f, 100f, 8f, commandIndex = 3),
            BlurRegion(20f, 20f, 50f, 50f, 12f, commandIndex = 6)
        )

        val segments = planSegments(commands, regions.reversed())

        assertEquals(5, segments.size)
        assertEquals(listOf(0, 1, 2), segments[0].indices)
        assertTrue(segments[0].regions.isEmpty())
        assertEquals(3, segments[1].regions.single().commandIndex)
        assertEquals(listOf(3, 4, 5), segments[2].indices)
        assertTrue(segments[2].regions.isEmpty())
        assertEquals(6, segments[3].regions.single().commandIndex)
        assertEquals(listOf(6, 7), segments[4].indices)
    }

    @Test
    fun `blur region at index 0 produces empty first segment`() {
        val commands = listOf(command(0), command(1), command(2))
        val regions = listOf(
            BlurRegion(0f, 0f, 100f, 100f, 8f, commandIndex = 0)
        )

        val segments = planSegments(commands, regions)

        assertEquals(2, segments.size)
        assertTrue(segments[0].batches.isEmpty())
        assertEquals(regions, segments[0].regions)
        assertEquals(listOf(0, 1, 2), segments[1].indices)
    }

    @Test
    fun `blur region at the end produces empty last command segment`() {
        val commands = listOf(command(0), command(1), command(2))
        val regions = listOf(
            BlurRegion(0f, 0f, 100f, 100f, 8f, commandIndex = 3)
        )

        val segments = planSegments(commands, regions)

        assertEquals(2, segments.size)
        assertEquals(listOf(0, 1, 2), segments[0].indices)
        assertEquals(regions, segments[1].regions)
        assertTrue(segments[1].batches.isEmpty())
    }

    @Test
    fun `three blur regions produce correct segments`() {
        val commands = listOf(
            command(0), command(1),
            command(2), command(3),
            command(4), command(5),
            command(6)
        )
        val regions = listOf(
            BlurRegion(0f, 0f, 10f, 10f, 8f, commandIndex = 2),
            BlurRegion(10f, 10f, 20f, 20f, 12f, commandIndex = 4),
            BlurRegion(30f, 30f, 40f, 40f, 16f, commandIndex = 6)
        )

        val segments = planSegments(commands, regions)

        assertEquals(7, segments.size)
        assertEquals(listOf(0, 1), segments[0].indices)
        assertEquals(regions[0], segments[1].regions.single())
        assertEquals(listOf(2, 3), segments[2].indices)
        assertEquals(regions[1], segments[3].regions.single())
        assertEquals(listOf(4, 5), segments[4].indices)
        assertEquals(regions[2], segments[5].regions.single())
        assertEquals(listOf(6), segments[6].indices)
    }

    @Test
    fun `adjacent blur regions with no commands between them`() {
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

package org.academy.internal.client.ability.program

import com.google.gson.JsonPrimitive
import net.minecraft.network.chat.Component
import org.academy.internal.client.ability.program.ProgramConfigurationOptions
import org.academy.internal.client.gui.layout.ProgramEditorBounds
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProgramOptionPickerTest {
    private val panel = ProgramEditorBounds(4, 4, 312, 232)
    private val anchor = ProgramEditorBounds(184, 52, 118, 14)
    private val options = List(21) {
        ProgramConfigurationOptions.Option(JsonPrimitive("academy:type_$it"), Component.literal("选项 $it"))
    }

    private fun picker(
        current: JsonPrimitive = options.first().value(),
        target: ProgramEditorBounds = anchor,
        viewport: ProgramEditorBounds = panel
    ) = ProgramOptionPicker(options, current, target, viewport) { it.length * 8f }

    @Test
    fun `variable types open a picker and short shared types keep step buttons`() {
        val catalog = AbilityProgramDefinitions.require(org.academy.AcademyCraft.academy("accelerator")).editorCatalog()
        val variable = catalog.entry(CommonProgramNodeIds.VARIABLE_SET)!!
        val shared = catalog.entry(CommonProgramNodeIds.SHARED_VARIABLE_SET)!!
        val long = ProgramConfigurationOptions.options(variable, "type", variable.defaultConfiguration().asJsonObject["type"])
        val short = ProgramConfigurationOptions.options(shared, "type", shared.defaultConfiguration().asJsonObject["type"])
        assertTrue(ProgramOptionPicker.usesDropdown(long.size))
        assertFalse(ProgramOptionPicker.usesDropdown(short.size))
        assertEquals(short.last(), ProgramConfigurationOptions.step(short, short.first().value(), -1))
    }

    @Test
    fun `filter uses both localized labels and raw identifiers and restores current value`() {
        val picker = picker(options.last().value())
        assertEquals(20, picker.cursor)
        assertEquals(13, picker.centeredRow())
        picker.filter(" 选项 19 ")
        assertEquals(options[19], picker.matches.single().option)
        assertFalse(picker.matches.single().current)
        picker.filter("ACADEMY:TYPE_20")
        assertTrue(picker.matches.single().current)
        picker.filter("unknown")
        assertTrue(picker.matches.isEmpty())
        assertEquals(0, picker.move(1, 0))
        assertEquals(-1, picker.cursor)
        picker.filter("")
        assertEquals(options.last(), picker.matches[picker.cursor].option)
    }

    @Test
    fun `page and wheel navigation keep cursor visible and hit tests respect clipping`() {
        val picker = picker()
        assertEquals(1, picker.move(picker.visibleRows, 0))
        assertEquals(8, picker.cursor)
        val lastPage = picker.move(100, 1)
        assertEquals(13, lastPage)
        assertEquals(20, picker.cursor)
        picker.followScroll(1)
        assertEquals(8, picker.cursor)
        assertEquals(0, picker.move(-100, 1))
        assertEquals(0, picker.cursor)

        val x = picker.list.x.toDouble()
        val y = picker.list.y.toDouble()
        val offset = ProgramOptionPicker.ROW * 1.5f
        assertEquals(1, picker.rowAt(x, y, offset))
        assertEquals(2, picker.rowAt(x, y + 8, offset))
        assertEquals(-1, picker.rowAt(x, y - 1, offset))
        assertEquals(-1, picker.rowAt(picker.list.right.toDouble(), y, offset))
        assertEquals(-1, picker.rowAt(x, picker.list.bottom.toDouble(), offset))
        picker.filter("type_15")
        assertEquals(-1, picker.rowAt(x, y + 16, 0f))
    }

    @Test
    fun `opens upward near bottom and stays inside narrow or short panels`() {
        for (viewport in listOf(panel, ProgramEditorBounds(8, 4, 148, 126))) {
            for (y in listOf(viewport.y, viewport.y + viewport.height / 2, viewport.bottom - anchor.height)) {
                val target = anchor.copy(x = viewport.x + 8, y = y)
                val picker = picker(JsonPrimitive("missing"), target, viewport)
                assertFalse(picker.matches.any { it.current })
                assertTrue(picker.visibleRows in 1..8)
                assertTrue(picker.bounds.x >= viewport.x && picker.bounds.right <= viewport.right)
                assertTrue(picker.bounds.y >= viewport.y && picker.bounds.bottom <= viewport.bottom)
                assertTrue(picker.list.bottom <= picker.bounds.bottom)
                assertTrue(picker.bounds.bottom <= target.y || picker.bounds.y >= target.bottom)
            }
        }
    }

    @Test
    fun `filters both opening directions down to one row without moving search or retaining stale hits`() {
        for (target in listOf(anchor, anchor.copy(y = 205))) {
            val picker = picker(target = target)
            val fullBounds = picker.bounds
            val searchY = fullBounds.y + picker.searchY
            val farY = if (fullBounds.y > target.y) fullBounds.bottom - 5 else fullBounds.y + 5
            for ((query, rows) in listOf("type_2" to 2, "type_20" to 1, "unknown" to 1)) {
                picker.filter(query)
                assertEquals(rows, picker.visibleRows)
                assertEquals(searchY, picker.bounds.y + picker.searchY)
                assertEquals(rows * ProgramOptionPicker.ROW, picker.list.height)
                assertEquals(fullBounds.height - (8 - rows) * ProgramOptionPicker.ROW, picker.bounds.height)
                assertFalse(picker.bounds.contains(picker.list.x.toDouble(), farY.toDouble()))
                assertEquals(-1, picker.rowAt(picker.list.x.toDouble(), farY.toDouble(), 0f))
                assertTrue(picker.list.bottom <= searchY || picker.list.y >= searchY + 15)
            }
            picker.filter("")
            assertEquals(fullBounds, picker.bounds)
        }
    }

    @Test
    fun `aligns with wide fields and grows only for compact fields or long labels`() {
        val field = anchor.copy(x = 168, width = 136)
        val aligned = picker(target = field)
        assertEquals(field.x, aligned.bounds.x)
        assertEquals(field.width, aligned.bounds.width)
        assertEquals(168, picker().bounds.width)
        val long = ProgramOptionPicker(options, options.first().value(), field, panel) { 170f }
        assertTrue(long.list.width - ProgramOptionPicker.LABEL_INSET >= 170)
        assertEquals(panel.right, long.bounds.right)
        val original = long.bounds.width
        long.filter("type_20")
        assertEquals(original, long.bounds.width)
    }
}

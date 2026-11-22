package org.academy.internal.client.gui.layout

import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.FrameLayoutWidget

internal class ProgramEditorLayout(
    val root: FrameLayoutWidget,
    val panel: FrameLayoutWidget,
    val palette: FrameLayoutWidget,
    val canvas: FrameLayoutWidget,
    val inspector: FrameLayoutWidget
)

internal enum class ProgramEditorVariant(val paletteWidth: Float, val inspectorWidth: Float) {
    COMPACT(18f, 18f),
    MEDIUM(96f, 18f),
    WIDE(112f, 128f);

    companion object {
        fun of(compactLeft: Boolean, compactRight: Boolean): ProgramEditorVariant = when {
            compactLeft -> COMPACT
            compactRight -> MEDIUM
            else -> WIDE
        }
    }
}

internal fun buildProgramEditorLayout(variant: ProgramEditorVariant): ProgramEditorLayout {
    val root = FrameLayoutWidget()
    root.layoutParams = FrameLayoutWidget.LayoutParams()

    val panel = FrameLayoutWidget()
    root.addChild("panel", panel)
    panel.lp {
        sizeMode(SizeMode.MATCH_PARENT)
        margin(2f)
    }

    panel.fill(PANEL_BACKGROUND, "panel_background") { matchParent() }
    panel.fill(PANEL_EDGE, "border_top") {
        matchWidth()
        height(1f)
        gravity(Gravity.TOP)
    }
    panel.fill(PANEL_EDGE, "border_bottom") {
        matchWidth()
        height(1f)
        gravity(Gravity.BOTTOM)
    }
    panel.fill(PANEL_EDGE_DIM, "border_left") {
        width(1f)
        matchHeight()
        gravity(Gravity.LEFT)
    }
    panel.fill(PANEL_EDGE_DIM, "border_right") {
        width(1f)
        matchHeight()
        gravity(Gravity.RIGHT)
    }
    panel.fill(DIVIDER, "title_divider") {
        matchWidth()
        height(1f)
        margin(7f, 20f, 7f, 0f)
    }
    panel.fill(ACCENT, "title_accent") {
        size(2f, 8f)
        margin(7f, 6f, 0f, 0f)
    }

    val body = panel.row("body", spacing = 3f) {
        lp {
            sizeMode(SizeMode.MATCH_PARENT)
            marginTop(22f)
            marginBottom(18f)
        }

        frame("palette") {
            lp {
                width(variant.paletteWidth)
                matchHeight()
            }
            fill(SECTION_BACKGROUND, "palette_background") { matchParent() }
        }
        frame("canvas") {
            lp {
                width(0f)
                matchHeight()
                weight(1f)
            }
            fill(CANVAS_BACKGROUND, "canvas_background") { matchParent() }
        }
        frame("inspector") {
            lp {
                width(variant.inspectorWidth)
                matchHeight()
            }
            fill(SECTION_BACKGROUND, "inspector_background") { matchParent() }
        }
    }

    return ProgramEditorLayout(
        root = root,
        panel = panel,
        palette = body.children["palette"] as FrameLayoutWidget,
        canvas = body.children["canvas"] as FrameLayoutWidget,
        inspector = body.children["inspector"] as FrameLayoutWidget
    )
}

// Ordered as in the task editor's existing toolbar. Precision uses a subset in the header.
internal enum class ProgramEditorTool(val label: String, val glyph: String) {
    DELETE("delete", "X"),
    COPY("copy", "C"),
    PASTE("paste", "P"),
    UNDO("undo", "<"),
    REDO("redo", ">"),
    AUTO_LAYOUT("auto_layout", "A"),
    FIT("fit", "F"),
    EXPORT("export", "E"),
    IMPORT("import", "I"),
    SAVE("save", "S"),
    RESTORE("restore", "R"),
    UPGRADE("upgrade_numeric", "U")
}

internal data class ProgramEditorBounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height

    fun contains(x: Double, y: Double): Boolean = x >= this.x && x < right && y >= this.y && y < bottom
}

internal data class ProgramEditorToolPlacement(val tool: ProgramEditorTool, val bounds: ProgramEditorBounds)

internal class PrecisionEditorChrome(
    val panel: ProgramEditorBounds,
    val title: ProgramEditorBounds?,
    val titleY: Int,
    val slots: List<ProgramEditorBounds>,
    val tools: List<ProgramEditorToolPlacement>,
    val more: ProgramEditorBounds,
    val menu: ProgramEditorBounds,
    val menuTools: List<ProgramEditorToolPlacement>,
    val footer: ProgramEditorBounds,
    val activeSlot: ProgramEditorBounds,
    val status: ProgramEditorBounds,
    val save: ProgramEditorBounds
)

internal fun buildPrecisionEditorChrome(
    panel: ProgramEditorBounds,
    slotCount: Int,
    guideWidth: Int
): PrecisionEditorChrome {
    require(slotCount > 0)
    val titleY = panel.y + 5
    val title = if (panel.width >= 620) ProgramEditorBounds(panel.x + 12, titleY, 84, 12) else null
    val slotsX = panel.x + if (title == null) 4 else 100
    val more = ProgramEditorBounds(panel.right - guideWidth - 44, panel.y + 2, 44, 16)
    val toolsX = more.x - precisionTopTools.size * 16
    val tools = precisionTopTools.mapIndexed { index, tool ->
        ProgramEditorToolPlacement(tool, ProgramEditorBounds(toolsX + index * 16, panel.y + 3, 14, 14))
    }
    val slotWidth = ((toolsX - slotsX - slotCount * 2) / slotCount).coerceIn(1, 38)
    val slots = List(slotCount) { index ->
        ProgramEditorBounds(slotsX + index * (slotWidth + 2), panel.y + 2, slotWidth, 16)
    }

    // Match the existing workspace bottom margin, without reducing the canvas or drawers.
    val footer = ProgramEditorBounds(panel.x + 1, panel.bottom - 18, panel.width - 2, 17)
    val save = ProgramEditorBounds(panel.right - 62, footer.y + 2, 58, 14)
    val activeSlot = ProgramEditorBounds(panel.x + 5, footer.y + 2, 52, 14)
    val status = ProgramEditorBounds(activeSlot.right + 4, footer.y + 2, save.x - activeSlot.right - 8, 14)

    val menuY = panel.y + 22
    val menuWidth = minOf(154, more.right - panel.x - 4)
    val rowHeight = ((footer.y - menuY - 4) / precisionMenuTools.size).coerceIn(1, 14)
    val menu = ProgramEditorBounds(more.right - menuWidth, menuY, menuWidth, precisionMenuTools.size * rowHeight + 4)
    val menuTools = precisionMenuTools.mapIndexed { index, tool ->
        ProgramEditorToolPlacement(tool, ProgramEditorBounds(menu.x + 2, menu.y + 2 + index * rowHeight,
            menu.width - 4, rowHeight))
    }
    return PrecisionEditorChrome(panel, title, titleY, slots, tools, more, menu, menuTools, footer, activeSlot, status, save)
}

private val precisionTopTools = listOf(ProgramEditorTool.UNDO, ProgramEditorTool.REDO, ProgramEditorTool.FIT)
private val precisionMenuTools = listOf(
    ProgramEditorTool.DELETE, ProgramEditorTool.COPY, ProgramEditorTool.PASTE, ProgramEditorTool.AUTO_LAYOUT,
    ProgramEditorTool.EXPORT, ProgramEditorTool.IMPORT, ProgramEditorTool.RESTORE, ProgramEditorTool.UPGRADE
)

private const val PANEL_BACKGROUND = 0x28000000
private const val PANEL_EDGE = 0xD9FFFFFF.toInt()
private const val PANEL_EDGE_DIM = 0x55FFFFFF.toInt()
private const val DIVIDER = 0x80FFFFFF.toInt()
private const val ACCENT = 0xFFFF6C00.toInt()
private const val SECTION_BACKGROUND = 0x18000000
private const val CANVAS_BACKGROUND = 0x20000000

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

internal fun buildProgramEditorLayout(variant: ProgramEditorVariant): ProgramEditorLayout =
    buildProgramEditorLayout(variant.paletteWidth, variant.inspectorWidth)

internal fun buildProgramEditorLayout(paletteWidth: Float, inspectorWidth: Float): ProgramEditorLayout {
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
        marginVertical(1f)
        gravity(Gravity.LEFT)
    }
    panel.fill(PANEL_EDGE_DIM, "border_right") {
        width(1f)
        matchHeight()
        marginVertical(1f)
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
                width(paletteWidth)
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
                width(inspectorWidth)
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
    UPGRADE("upgrade_numeric", "U"),
    PACKAGES("packages", "P")
}

internal data class ProgramEditorBounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height

    fun contains(x: Double, y: Double): Boolean = x >= this.x && x < right && y >= this.y && y < bottom
}

internal data class ProgramEditorToolPlacement(val tool: ProgramEditorTool, val bounds: ProgramEditorBounds)

internal class PrecisionEditorChrome(
    val panel: ProgramEditorBounds,
    val title: ProgramEditorBounds,
    val headerRule: ProgramEditorBounds,
    val palette: ProgramEditorBounds,
    val canvas: ProgramEditorBounds,
    val inspector: ProgramEditorBounds,
    val canvasCaption: ProgramEditorBounds,
    val compactLeft: Boolean,
    val compactRight: Boolean,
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
    guideWidth: Int,
    titleWidth: Int,
    collapseLeft: Boolean = false,
    collapseRight: Boolean = false
): PrecisionEditorChrome {
    val contentX = panel.x + 8
    val more = ProgramEditorBounds(panel.right - guideWidth - 46, panel.y + 4, 42, 16)
    val toolsX = more.x - precisionTopTools.size * 17 - 4
    val tools = precisionTopTools.mapIndexed { index, tool ->
        ProgramEditorToolPlacement(tool, ProgramEditorBounds(toolsX + index * 17, more.y, 15, more.height))
    }
    val singleRow = toolsX - contentX >= titleWidth + 18 + slotCount * 18
    val slotStart = if (singleRow) contentX + titleWidth + 12 else contentX
    val slotEnd = if (singleRow) toolsX - 6 else panel.right - 8
    val slotWidth = ((slotEnd - slotStart) / slotCount - 2).coerceIn(1, 32)
    val slotX = (slotStart + slotEnd - (slotWidth + 2) * slotCount) / 2
    val slots = List(slotCount) { index ->
        ProgramEditorBounds(slotX + index * (slotWidth + 2), more.y + if (singleRow) 0 else 19, slotWidth, 16)
    }
    val title = ProgramEditorBounds(contentX, more.y + 3,
        if (singleRow) titleWidth else (toolsX - contentX - 6).coerceAtLeast(1), 12)
    val headerRule = ProgramEditorBounds(panel.x, panel.y + if (singleRow) 24 else 42, panel.width, 1)

    val footer = ProgramEditorBounds(panel.x, panel.bottom - 25, panel.width, 25)
    val save = ProgramEditorBounds(panel.right - 74, footer.y + 4, 66, 17)
    val activeSlot = ProgramEditorBounds(contentX + 5, save.y, 44, save.height)
    val status = ProgramEditorBounds(activeSlot.right + 4, save.y, save.x - activeSlot.right - 8, save.height)

    val compactLeft = panel.width < 350
    val compactRight = panel.width < 390
    val paletteWidth = if (compactLeft || collapseLeft) 18 else (panel.width / 5).coerceIn(90, 166)
    val inspectorWidth = if (compactRight || collapseRight) 18 else (panel.width * 23 / 100).coerceIn(104, 188)
    val bodyY = headerRule.bottom + 15
    val bodyHeight = (footer.y - bodyY - 4).coerceAtLeast(1)
    val palette = ProgramEditorBounds(panel.x + 1, bodyY, paletteWidth, bodyHeight)
    val inspector = ProgramEditorBounds(panel.right - inspectorWidth - 1, bodyY, inspectorWidth, bodyHeight)
    val canvas = ProgramEditorBounds(palette.right + 5, bodyY, (inspector.x - palette.right - 10).coerceAtLeast(1), bodyHeight)
    val caption = ProgramEditorBounds(canvas.x, headerRule.bottom + 4, canvas.width, 10)

    val menuY = headerRule.bottom
    val menuWidth = minOf(154, panel.width - 12)
    val menuRight = more.right.coerceAtLeast(panel.x + menuWidth + 6)
    val rowHeight = ((footer.y - menuY - 4) / precisionMenuTools.size).coerceIn(1, 14)
    val menu = ProgramEditorBounds(menuRight - menuWidth, menuY, menuWidth, precisionMenuTools.size * rowHeight + 4)
    val menuTools = precisionMenuTools.mapIndexed { index, tool ->
        ProgramEditorToolPlacement(tool, ProgramEditorBounds(menu.x + 2, menu.y + 2 + index * rowHeight,
            menu.width - 4, rowHeight))
    }
    return PrecisionEditorChrome(panel, title, headerRule, palette, canvas, inspector, caption, compactLeft, compactRight,
        slots, tools, more, menu, menuTools, footer, activeSlot, status, save)
}

private val precisionTopTools = listOf(ProgramEditorTool.UNDO, ProgramEditorTool.REDO, ProgramEditorTool.FIT)
private val precisionMenuTools = listOf(
    ProgramEditorTool.DELETE, ProgramEditorTool.COPY, ProgramEditorTool.PASTE, ProgramEditorTool.AUTO_LAYOUT,
    ProgramEditorTool.EXPORT, ProgramEditorTool.IMPORT, ProgramEditorTool.RESTORE,
    ProgramEditorTool.UPGRADE, ProgramEditorTool.PACKAGES
)

private const val PANEL_BACKGROUND = 0x28000000
private const val PANEL_EDGE = 0xD9FFFFFF.toInt()
private const val PANEL_EDGE_DIM = 0x55FFFFFF.toInt()
private const val DIVIDER = 0x80FFFFFF.toInt()
private const val ACCENT = 0xFFFF6C00.toInt()
private const val SECTION_BACKGROUND = 0x18000000
private const val CANVAS_BACKGROUND = 0x20000000

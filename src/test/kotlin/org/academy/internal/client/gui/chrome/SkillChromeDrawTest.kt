package org.academy.internal.client.gui.chrome

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SkillChromeDrawTest {

    @Test
    fun `strokeRectExact rasterizes every perimeter pixel including all four corners exactly once`() {
        for ((w, h, t) in listOf(
            Triple(1, 1, 1),
            Triple(2, 2, 1),
            Triple(3, 3, 1),
            Triple(16, 12, 1),
            Triple(64, 32, 1),
            Triple(20, 14, 2)
        )) {
            val counts = Array(h) { IntArray(w) }
            SkillChromeDraw.strokeRectExact(
                fill = { x0, y0, x1, y1, _ ->
                    for (py in y0 until y1) {
                        for (px in x0 until x1) {
                            counts[py][px]++
                        }
                    }
                },
                x = 0,
                y = 0,
                width = w,
                height = h,
                color = 0x66FFFFFF,
                thickness = t
            )
            for (py in 0 until h) {
                for (px in 0 until w) {
                    val onBorder = px < t || px >= w - t || py < t || py >= h - t
                    val expected = if (onBorder) 1 else 0
                    assertEquals(expected, counts[py][px], "Mismatch at ($px,$py) for ${w}x$h t=$t")
                }
            }
        }
    }

    @Test
    fun `drawTerminalFrame covers every pixel exactly once with zero overlap between interior edges and corner brackets`() {
        for ((w, h) in listOf(4 to 4, 12 to 12, 13 to 9, 80 to 40, 240 to 160)) {
            val counts = Array(h) { IntArray(w) }
            val colors = Array(h) { IntArray(w) }
            SkillChromeDraw.drawTerminalFrame(
                fill = { x0, y0, x1, y1, color ->
                    for (py in y0 until y1) {
                        for (px in x0 until x1) {
                            counts[py][px]++
                            colors[py][px] = color
                        }
                    }
                },
                x = 0,
                y = 0,
                width = w,
                height = h
            )
            for (py in 0 until h) {
                for (px in 0 until w) {
                    assertEquals(1, counts[py][px], "Pixel ($px,$py) drawn ${counts[py][px]} times in ${w}x$h frame")
                }
            }
            // All four exact corner pixels must carry the crisp corner bracket color
            assertEquals(SkillGuiTokens.BORDER_CORNER, colors[0][0])
            assertEquals(SkillGuiTokens.BORDER_CORNER, colors[0][w - 1])
            assertEquals(SkillGuiTokens.BORDER_CORNER, colors[h - 1][0])
            assertEquals(SkillGuiTokens.BORDER_CORNER, colors[h - 1][w - 1])
            // Interior pixel carries the glass panel background color
            assertEquals(SkillGuiTokens.SURFACE_PANEL, colors[h / 2][w / 2])
        }
    }

    @Test
    fun `scaffold bounds stay strictly inside viewport across compact standard and wide scales`() {
        for ((vw, vh) in listOf(220 to 150, 320 to 180, 359 to 219, 427 to 240, 520 to 300, 854 to 480)) {
            val overlay = SkillPanelScaffold.compactOverlayBounds(vw, vh)
            val panel = SkillPanelScaffold.standardPanelBounds(vw, vh)
            val workspace = SkillPanelScaffold.workspaceBounds(vw, vh)
            for (b in listOf(overlay, panel, workspace)) {
                assertTrue(b.x >= 0 && b.y >= 0, "Negative origin for $b in ${vw}x$vh")
                assertTrue(b.right <= vw && b.bottom <= vh, "Overflow for $b in ${vw}x$vh")
                assertTrue(b.width > 0 && b.height > 0, "Empty bounds for $b in ${vw}x$vh")
            }
        }
        assertEquals(SkillPanelScaffold.Tier.COMPACT, SkillPanelScaffold.tierFor(320, 240))
        assertEquals(SkillPanelScaffold.Tier.STANDARD, SkillPanelScaffold.tierFor(427, 240))
        assertEquals(SkillPanelScaffold.Tier.WIDE, SkillPanelScaffold.tierFor(640, 360))
    }

    @Test
    fun `clamped font size never drops below readable minimum`() {
        assertEquals(SkillGuiTokens.FONT_MIN_READABLE, SkillTypography.clampedFontSize(6.75f, 0.5f))
        assertEquals(8.0f, SkillTypography.clampedFontSize(8.0f, 1.0f))
        assertTrue(SkillTypography.clampedFontSize(7.5f, 0.6f, 7.0f) >= 7.0f)
    }

    @Test
    fun `drawScrollBar handles short heights without throwing and keeps thumb in bounds`() {
        for (h in listOf(0, 1, 2, 7, 8, 24, 100)) {
            for (scroll in listOf(0, 3, 10)) {
                val rects = mutableListOf<IntArray>()
                SkillChromeDraw.drawScrollBar(
                    fill = { x0, y0, x1, y1, _ -> rects.add(intArrayOf(x0, y0, x1, y1)) },
                    x = 10,
                    y = 20,
                    width = 4,
                    height = h,
                    scroll = scroll,
                    maxScroll = 10,
                    visibleFraction = 0.25f
                )
                if (h == 0) {
                    assertTrue(rects.isEmpty(), "Zero-height scrollbar must emit nothing")
                } else {
                    assertEquals(2, rects.size, "Expected track + thumb for height=$h")
                    val thumb = rects[1]
                    assertTrue(thumb[1] >= 20 && thumb[3] <= 20 + h, "Thumb Y out of bounds for height=$h")
                    assertTrue(thumb[3] > thumb[1], "Thumb height must be positive for height=$h")
                }
            }
        }
    }

    @Test
    fun `drawToggleSwitch keeps thumb strictly inside narrow and standard tracks`() {
        for ((w, h) in listOf(6 to 9, 8 to 6, 18 to 9, 22 to 10)) {
            for (checked in listOf(false, true)) {
                val rects = mutableListOf<IntArray>()
                SkillChromeDraw.drawToggleSwitch(
                    fill = { x0, y0, x1, y1, _ -> rects.add(intArrayOf(x0, y0, x1, y1)) },
                    x = 10,
                    y = 20,
                    width = w,
                    height = h,
                    checked = checked
                )
                assertEquals(2, rects.size)
                val thumb = rects[1]
                assertTrue(thumb[0] >= 11 && thumb[2] <= 10 + w - 1, "Thumb X overflow for ${w}x$h checked=$checked")
                assertTrue(thumb[1] >= 21 && thumb[3] <= 20 + h - 1, "Thumb Y overflow for ${w}x$h checked=$checked")
                assertTrue(thumb[2] > thumb[0] && thumb[3] > thumb[1])
            }
        }
    }

    @Test
    fun `drawPlaneControl primary paints every pixel once even for tiny sizes`() {
        for ((w, h) in listOf(1 to 1, 2 to 2, 2 to 10, 10 to 2, 3 to 3, 24 to 14)) {
            val counts = Array(h) { IntArray(w) }
            SkillChromeDraw.drawPlaneControl(
                fill = { x0, y0, x1, y1, _ ->
                    for (py in y0 until y1) {
                        for (px in x0 until x1) {
                            counts[py][px]++
                        }
                    }
                },
                x = 0,
                y = 0,
                width = w,
                height = h,
                primary = true
            )
            for (py in 0 until h) {
                for (px in 0 until w) {
                    assertEquals(1, counts[py][px], "Primary control double-painted ($px,$py) for ${w}x$h")
                }
            }
        }
    }

    @Test
    fun `drawUnderlineInput skips empty background when height is 1`() {
        val rects = mutableListOf<IntArray>()
        SkillChromeDraw.drawUnderlineInput(
            fill = { x0, y0, x1, y1, _ -> rects.add(intArrayOf(x0, y0, x1, y1)) },
            x = 4,
            y = 8,
            width = 40,
            height = 1,
            focused = true
        )
        assertEquals(1, rects.size)
        assertEquals(8, rects[0][1])
        assertEquals(9, rects[0][3])
    }
}

package org.academy.internal.client.gui.screen

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.ImageWidget
import org.academy.api.client.render.Render.RenderPipelines
import org.academy.api.client.render.gpu.CompareOp
import org.academy.api.client.resources.R
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AbilityDeveloperRenderingTest {
    @Test
    fun `lines wait for the last visible node on their page and retain their stagger`() = FrameReplay().use { driver ->
        val nodes = listOf(1f, 0.7f, 0.25f).mapIndexed { index, opacity ->
            FillWidget(-1).apply {
                alpha = opacity
                driver.a.addChild("node_$index", this)
            }
        }
        val lines = List(2) { index ->
            FillWidget(-1).apply {
                alpha = 0.4f
                driver.a.addChild("line_$index", this)
            }
        }
        val single = FillWidget(-1)
        val earlyLine = FillWidget(-1)
        driver.b.addChild("node", single)
        driver.b.addChild("line", earlyLine)
        animateSkillPage(nodes, lines)
        animateSkillPage(listOf(single), listOf(earlyLine))
        for (ms in listOf(0L, 200L, 225L, 226L, 250L, 251L, 600L, 649L, 650L)) {
            driver.frame(ms)
            assertTrue(lines.all { it.alpha == 0f && it.scaleX == 0f })
            assertEquals(listOf(200L, 225L, 250L).count { ms > it }, nodes.count { it.alpha > 0f })
            if (ms == 600L) {
                assertEquals(1f, single.alpha)
                assertEquals(0f, earlyLine.alpha)
                assertTrue(nodes.last().alpha < 0.25f)
            }
        }
        assertTrue(earlyLine.alpha > 0f)
        assertEquals(listOf(1f, 0.7f, 0.25f), nodes.map { it.alpha })
        driver.frame(710)
        assertTrue(lines.first().scaleX in 0.01f..0.99f)
        assertEquals(lines.first().scaleX * 0.4f, lines.first().alpha)
        assertEquals(0f, lines.last().alpha)
        driver.frame(711)
        assertTrue(lines.last().scaleX > 0f)
        driver.frame(1010)
        assertTrue(lines.all { it.alpha == 0.4f && it.scaleX == 1f })
    }

    @Test
    fun `logo layers box under glow and keeps the original for categories without glow`() {
        fun textures(icon: ResourceLocation): List<ResourceLocation> {
            val logo = FrameLayoutWidget().abilityLogo(icon) {
                javaClass.getResource("/assets/${it.namespace}/${it.path}") != null
            }
            return logo.children.values.map { ((it as ImageWidget).textureSource as IdentifierTextureSource).identifier }
        }

        val box = R.textures.gui.icon.icon_box
        assertNotNull(javaClass.getResource("/assets/${box.namespace}/${box.path}"))
        assertEquals(listOf(box, R.textures.ability.level0.icon_glow), textures(R.textures.ability.level0.icon))
        assertEquals(listOf(box, R.textures.ability.teleport.icon_glow), textures(R.textures.ability.teleport.icon))
        val custom = ResourceLocation.fromNamespaceAndPath("addon", "textures/ability/custom/icon.png")
        assertEquals(listOf(box, custom), textures(custom))
    }

    @Test
    fun `node layers share coverage and lines only test it without masking one another`() {
        for (pipeline in listOf(
            RenderPipelines.SKILL_NODE,
            RenderPipelines.SKILL_NODE_ICON,
            RenderPipelines.SKILL_NODE_PROGRESS
        )) {
            assertTrue("WRITE_COVERAGE" in pipeline.shaderDefines)
            val depth = requireNotNull(pipeline.depthStencilState)
            assertEquals(CompareOp.ALWAYS_PASS, depth.comparison())
            assertTrue(depth.depthWrite())
        }
        val line = requireNotNull(RenderPipelines.SKILL_LINE.depthStencilState)
        assertEquals(CompareOp.GREATER_THAN, line.comparison())
        assertFalse(line.depthWrite())
        assertNull(RenderPipelines.IMAGE.depthStencilState)
        assertNull(RenderPipelines.IMAGE_CIRCLE.depthStencilState)
        assertNull(RenderPipelines.SKILL_PROGRESS.depthStencilState)
    }
}

package org.academy.api.client.gui.render

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.ImageCircleDrawCommand
import org.academy.api.client.gui.environment.DynamicUiTextures
import org.academy.api.client.gui.environment.ResolvedTexture
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.widget.CircleImageWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TexturePublicationTest {
    @Test
    fun `same identifier changes both cached circles at publication and leaves the sealed frame intact`() =
        FrameReplay().use {
            val retired = mutableListOf<AutoCloseable>()
            val textures = DynamicUiTextures(retired::add)
            val env = UiEnvironment.get()
            UiEnvironment.set(object : UiEnvironment by env {
                override val dynamicTextures = textures
                override fun loadTexture(identifier: ResourceLocation): GpuTextureView = error("unpublished $identifier")
            })
            val id = ResourceLocation.fromNamespaceAndPath("academy", "avatar")
            val sampler = fakeBinding<GpuSampler>()
            val red = fakeBinding<GpuTextureView>()
            val blue = fakeBinding<GpuTextureView>()
            val releases = mutableListOf<String>()
            val source = IdentifierTextureSource(id)
            val viewport = RenderViewport(44, 44, 22f, 22f)
            fun circle(): () -> ImageCircleDrawCommand {
                val cache = DrawingCache()
                val plans = BatchProcessor.PlanCache()
                val overlay = FillRectDrawCommand(2f, 2f, 1f, 1f, 1f, 1f)
                val avatar = CircleImageWidget(id).apply {
                    textureSource = source
                    setSampler(sampler)
                }
                val root = FrameLayoutWidget().apply {
                    addChild("avatar", avatar)
                    layout(0f, 0f, 22f, 22f)
                }
                avatar.layout(0f, 0f, 22f, 22f)
                return {
                    val frame = cache.record(root, 1, viewport, 2f, RenderMode.NORMAL, true) { it.drawWidget(root) }
                    val cursor = frame.commands.single().copy(command = overlay, commandIndex = 1)
                    val plan = BatchProcessor.prepare(
                        frame.commands + cursor,
                        frame.regions,
                        RenderMode.NORMAL,
                        viewport,
                        BatchProcessor.PlanningOptions(),
                        plans
                    )
                    val command = plan.single().batches.first().ops.single().command
                    assertSame(frame.commands.single().command, command)
                    command as ImageCircleDrawCommand
                }
            }

            val a = circle()
            val b = circle()
            textures.stage(id, ResolvedTexture(red, sampler)) { releases += "red" }
            UiFrame.onFrame()
            val oldA = a()
            textures.stage(id, ResolvedTexture(blue, sampler)) { releases += "blue" }
            val oldB = b()
            assertSame(oldA, a())
            assertSame(red, oldB.textures.single().view)
            assertTrue(retired.isEmpty())
            UiFrame.onFrame()
            val newA = a()
            val newB = b()
            assertSame(red, oldA.textures.single().view)
            assertSame(blue, newA.textures.single().view)
            assertSame(blue, newB.textures.single().view)
            assertSame(sampler, newA.textures.single().sampler)
            assertTrue(releases.isEmpty())
            retired.removeFirst().close()
            textures.stage(id.withPath("other"), ResolvedTexture(fakeBinding(), sampler)) { releases += "other" }
            UiFrame.onFrame()
            assertSame(newA, a())
            assertSame(newB, b())
            textures.close()
            textures.close()
            retired.forEach(AutoCloseable::close)
            assertEquals(listOf("red", "blue", "other"), releases)
        }
}

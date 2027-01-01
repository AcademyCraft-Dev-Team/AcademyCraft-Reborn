package org.academy.internal.client.validation

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.render.CommandExecutor
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.screen.ScreenFrames
import org.academy.api.client.gui.widget.FrameLayoutWidget
import java.nio.file.Path

class UploadClientSmoke {
    private val mc = Minecraft.getInstance()
    private val frames = ScreenFrames()
    private val buffers = mutableListOf<GpuBuffer>()
    private val failure = IllegalStateException("Injected fence failure")
    private var failFence = false
    private val executor = CommandExecutor(4096, { size ->
        val usage = GpuBuffer.USAGE_VERTEX or GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_MAP_WRITE
        RenderSystem.getDevice().createBuffer({ "Upload smoke" }, usage, size).also(buffers::add)
    }, {
        if (failFence) throw failure
        RenderSystem.getDevice().createCommandEncoder().createFence()
    })
    private lateinit var context: UiContext
    private lateinit var root: FrameLayoutWidget
    private lateinit var target: TextureTarget
    private lateinit var view: GpuTextureView
    private var step = 0
    private var elapsed = 0
    private var reads = 0

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        check(++elapsed < 300) { "Upload timeout: step=$step reads=$reads ${executor.capacity()}" }
        when (step) {
            0 -> {
                check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/upload"))
                context = UiContext(executor)
                root = FrameLayoutWidget().apply {
                    fill(0xffff0000.toInt()) { lp { matchParent() } }
                    dispatchAttached()
                }
                target = TextureTarget("Upload", 32, 32, GpuFormat.RGBA8_UNORM, null)
                view = checkNotNull(target.colorTextureView)
                draw()
            }

            1 -> {
                failFence = true
                draw()
                check(executor.capacity() == CommandExecutor.Capacity(0, 0, 0, 4096))
                check(!buffers.single().isClosed)
            }

            2 -> {
                check(!buffers.single().isClosed && executor.capacity().isolated == 4096L)
                failFence = false
                draw()
                check(buffers.size == 2 && buffers.first() !== buffers.last())
            }

            3 -> {
                if (!buffers.first().isClosed || executor.capacity().inFlight != 0L) return
                check(executor.capacity() == CommandExecutor.Capacity(4096, 0, 0, 0))
                root.dispatchDetached()
                context.close()
                context.close()
                UiContext.retire(target::destroyBuffers)
            }

            4 -> {
                if (!view.isClosed || !view.texture().isClosed || buffers.any { !it.isClosed } || reads != 3) return
                check(executor.capacity() == CommandExecutor.Capacity(0, 0, 0, 0))
                check(frames.snapshot() == UiFrameAccounting.Snapshot(3, 2, 0, 0, 1, 0))
                AcademyCraft.getLogger()
                    .info("UI_UPLOAD_SMOKE_PASSED elapsed={} reads={} stats={}", elapsed, reads, frames.snapshot())
                NeoForge.EVENT_BUS.unregister(this)
                mc.stop()
            }
        }
        step++
    }

    private fun draw() {
        val packet = checkNotNull(context.record(root, 0.0, 0.0, 0f, 16f, 16f, 2f, 32, 32))
        frames.publish(packet)
        check(frames.reference(packet) { true })
        val expected = if (failFence) 0 else 0xffff0000.toInt()
        try {
            frames.submit { context.submit(target, true, it).also { result -> check(result == UploadResult.CONSUMED) } }
            check(!failFence)
        } catch (error: IllegalStateException) {
            if (!failFence || error !== failure) throw error
        }
        check(frames.snapshot().outstanding == 0)
        readUiPixels(target, 32, 32) { image ->
            check(image.pixels.all { it == expected }) { "Expected ${expected.toHexString()}" }
            reads++
        }
    }
}

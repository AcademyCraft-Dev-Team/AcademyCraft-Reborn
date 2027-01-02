package org.academy.internal.client.hud

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.gui.GuiGraphicsExtractor
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.frame.UiFrameAccounting.Outcome
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.screen.extractUiOutput
import org.joml.Vector4f

internal class HudGuiFrame {
    private val accounting = UiFrameAccounting()
    private var referenced = false
    private var pending = false
    private var invalidated = false
    val ready get() = pending && !invalidated

    fun reference(register: () -> Boolean) {
        if (referenced || !register()) return
        referenced = true
        pending = true
        accounting.publish()
    }

    fun invalidate(): Boolean {
        invalidated = referenced
        return referenced
    }

    fun submit(visible: Boolean, clear: () -> Unit, draw: () -> Unit) {
        if (!pending) return
        pending = false
        accounting.submit settle@{
            invalidated = invalidated || !visible
            try {
                clear()
                if (invalidated) return@settle Outcome.STALE
                draw()
                if (invalidated) {
                    clear()
                    return@settle Outcome.STALE
                }
            } catch (failure: Throwable) {
                invalidated = true
                runCatching(clear).onFailure(failure::addSuppressed)
                throw failure
            }
            Outcome.CONSUMED
        }
    }

    fun finish(): Boolean {
        if (pending) accounting.settle(Outcome.DISCARDED)
        val reusable = referenced && !invalidated && !pending
        referenced = false
        pending = false
        invalidated = false
        return reusable
    }

    fun snapshot() = accounting.snapshot()
}

internal class HudGuiOutput : AutoCloseable {
    private val frame = HudGuiFrame()
    private var target: RenderTarget? = null
    val ready get() = frame.ready

    fun reference(graphics: GuiGraphicsExtractor, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        frame.reference {
            val cached = target
            if (cached != null && (cached.width != width || cached.height != height)) retire()
            val output = target ?: TextureTarget("HUD-after-hotbar", width, height, GpuFormat.RGBA8_UNORM, null)
                .also { target = it }
            output.extractUiOutput(graphics)
        }
    }

    fun invalidate() {
        if (!frame.invalidate()) retire()
    }

    fun submit(visible: Boolean, draw: (RenderTarget) -> Unit) {
        val output = target ?: return
        frame.submit(visible, {
            RenderSystem.getDevice().createCommandEncoder()
                .clearColorTexture(checkNotNull(output.colorTexture), Vector4f(0f))
        }) { draw(output) }
    }

    fun finishFrame() {
        if (!frame.finish()) retire()
    }

    fun snapshot() = frame.snapshot()

    private fun retire() {
        target?.let { UiContext.retire(it::destroyBuffers) }
        target = null
    }

    override fun close() {
        frame.finish()
        retire()
    }
}

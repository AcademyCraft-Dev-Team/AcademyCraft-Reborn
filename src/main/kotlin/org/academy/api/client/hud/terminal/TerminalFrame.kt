package org.academy.api.client.hud.terminal

import com.mojang.blaze3d.buffers.Std140Builder
import com.mojang.blaze3d.buffers.Std140SizeCalculator
import net.minecraft.client.renderer.DynamicUniformStorage.DynamicUniform
import net.minecraft.util.Mth
import org.academy.api.client.gui.command.LocalBounds
import org.academy.api.client.gui.command.PosTexRectDrawCommand
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.UiRecording
import org.academy.api.client.render.Render
import org.academy.api.client.render.UniformPayload
import org.academy.api.client.resources.R
import org.academy.api.common.util.MathUtil
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import org.joml.Vector4f
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.tan

internal data class TerminalCursor(val x: Double, val y: Double) {
    fun dragFrom(previous: TerminalCursor, button: Int): MouseEvent =
        MouseEvent.createDragEvent(x, y, button, x - previous.x, y - previous.y)

    fun appendTo(context: Canvas) {
        context.pose().pushPose()
        try {
            context.pose().translate(x.toFloat() - 2f, y.toFloat() - 2f)
            submitGlowCommand(context, 4f, SDFData(Vector4f(0f, 0f, 0f, 0.75f), 0.5f, 0.5f))
            context.pose().translate(0.5f, 0.5f)
            submitGlowCommand(context, 3f, SDFData(Vector4f(1f), 0.5f, 0.25f))
        } finally {
            context.pose().popPose()
        }
    }

    private fun submitGlowCommand(context: Canvas, size: Float, sdfData: SDFData) {
        val glowCommand: PosTexRectDrawCommand = object : PosTexRectDrawCommand(
            Render.RenderPipelines.SDF_CIRCLE_GLOW,
            size,
            size,
            0f,
            0f,
            1f,
            1f,
            emptyList(),
            listOf(
                UniformPayload(
                    "GlowUniforms", SDFData::class.java, sdfData, SDFData.UBO_SIZE
                )
            )
        ) {
            override fun localBounds(): LocalBounds? = null
        }
        context.submit(glowCommand)
    }

    private data class SDFData(
        val color: Vector4f, val radius: Float,
        val softness: Float
    ) : DynamicUniform {
        override fun write(buffer: ByteBuffer) {
            Std140Builder.intoBuffer(buffer)
                .putVec4(color)
                .putFloat(radius)
                .putFloat(softness)
        }

        companion object {
            val UBO_SIZE: Int = Std140SizeCalculator().putVec4().putFloat().putFloat().get()
        }
    }

    companion object {
        fun fromWindow(x: Double, y: Double, width: Int, height: Int, guiWidth: Int, guiHeight: Int): TerminalCursor {
            require(width > 0 && height > 0)
            return TerminalCursor(
                (x * guiWidth / width).coerceIn(0.0, guiWidth.toDouble()),
                (y * guiHeight / height).coerceIn(0.0, guiHeight.toDouble())
            )
        }
    }
}

internal class TerminalFrame(
    val width: Int,
    val height: Int,
    private val guiWidth: Int,
    private val guiHeight: Int,
    val cursor: TerminalCursor,
    private val viewStateProgress: Float,
    private val viewMarginRight: Float,
    val blurRadius: Float,
    val recording: UiRecording
) {
    val aspectRatio = width.toFloat() / height
    val fovY = MathUtil.calculateVerticalFov(80.0, aspectRatio.toDouble()).toFloat()

    fun viewMatrix(): Matrix4f {
        val viewMatrix = Matrix4f().identity()

        val z = -2.5125f
        val scale = (2 * abs(z) * tan((fovY / 2).toDouble()) / guiHeight).toFloat()

        viewMatrix.translate(0.0f, 0.0f, z)
        viewMatrix.scale(scale, scale, scale)

        val dx = (cursor.x - guiWidth - viewMarginRight - R.ui.terminal_hud.main_width / 2f).toFloat()
        val dy = (cursor.y - guiHeight / 2.0f).toFloat()

        val rotateY = Mth.lerp(viewStateProgress, dx * 0.05f - 5, 0f)
        val rotateX = Mth.lerp(viewStateProgress, -dy * 0.05f - 1, 0f)
        val centerX: Float = (guiWidth / 2.0f) - viewMarginRight - R.ui.terminal_hud.main_width / 2f

        viewMatrix.translate(centerX, 0f, 0.0f)
        viewMatrix.rotate(
            Quaternionf().fromAxisAngleDeg(Vector3f(0.0f, 1.0f, 0.0f), rotateY)
        )
        viewMatrix.rotate(
            Quaternionf().fromAxisAngleDeg(Vector3f(1.0f, 0.0f, 0.0f), rotateX)
        )
        viewMatrix.translate(-centerX, 0f, 0.0f)

        viewMatrix.translate(-(guiWidth / 2.0f), -(guiHeight / 2.0f), 0.0f)

        return viewMatrix
    }
}

internal class TerminalFrames {
    private val pending = AtomicReference<TerminalFrame?>()
    private val accounting = UiFrameAccounting()

    fun publish(frame: TerminalFrame) {
        if (pending.getAndSet(frame) != null) accounting.settle(UiFrameAccounting.Outcome.REPLACED)
        accounting.publish()
    }

    fun consume(width: Int, height: Int, draw: (TerminalFrame) -> Boolean): Boolean {
        val frame = pending.getAndSet(null) ?: return false
        return accounting.submit {
            when {
                frame.width != width || frame.height != height -> UiFrameAccounting.Outcome.STALE
                draw(frame) -> UiFrameAccounting.Outcome.CONSUMED
                else -> UiFrameAccounting.Outcome.FAILED
            }
        } == UiFrameAccounting.Outcome.CONSUMED
    }

    fun discard() {
        if (pending.getAndSet(null) != null) accounting.settle(UiFrameAccounting.Outcome.DISCARDED)
    }

    internal fun accounting() = accounting.snapshot()
}

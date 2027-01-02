package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import kotlin.math.max
import kotlin.math.sqrt
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.widget.AbstractWidget
import org.academy.api.client.gui.widget.Widget
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Quaternionfc
import java.util.*

enum class RenderMode { NORMAL, REFERENCE }

class Canvas @JvmOverloads constructor(
    val mode: RenderMode = RenderMode.NORMAL,
    internal val viewport: RenderViewport = RenderViewport.UNBOUNDED
) {
    val commands = mutableListOf<SubmittedCommand>()

    val density get() = UiEnvironment.get().density

    private var localRecorder: Canvas? = null
    private var localOps: MutableList<LocalDrawing.Op>? = null
    private val pose = PoseStack()
    private val pose2D = PoseStack2D()
    private val scissorStack: ScissorStack
    private val alphaStack: AlphaStack
    private val trace = if (UiSampleWindow.active.isBound) UiSampleWindow.active.get().trace else null
    private var occurrence = trace?.host
    private var placements: DrawingPlacements? = null
    val commandCounter get() = localOps?.size ?: commands.size

    val blurRegions = mutableListOf<BlurRegion>()

    init {
        scissorStack = ScissorStack()
        alphaStack = AlphaStack()
    }

    fun drawWidget(widget: Widget) {
        check(localOps == null) { "Draw children outside drawLocal" }
        placements?.let { return it.draw(this, widget) }
        if (trace == null || widget !is AbstractWidget) return widget.render(this)
        val previous = occurrence
        occurrence = trace.enter(widget, previous ?: trace.host)
        try {
            widget.render(this)
        } finally {
            occurrence = previous
        }
    }

    fun submit(command: DrawCommand) = submit(command, 1f)

    internal fun submit(command: DrawCommand, alphaMul: Float) {
        val currentPose = pose.last().copy()
        val ops = localOps
        if (ops != null) {
            ops.add(LocalDrawing.Op(command, currentPose, alphaMul))
        } else {
            requireRedraw()
            commands.add(
                SubmittedCommand(
                    command,
                    currentPose,
                    currentScissor(),
                    commandCounter,
                    alphaMul,
                    occurrence = occurrence
                )
            )
        }
    }

    internal fun recordLocal(draw: (Canvas) -> Unit): LocalDrawing {
        val local = localRecorder ?: Canvas().also { localRecorder = it }
        val ops = ArrayList<LocalDrawing.Op>()
        local.localOps = ops
        local.pose.pushPose()
        try {
            draw(local)
            local.pose.popPose()
            return LocalDrawing(ops)
        } catch (failure: Throwable) {
            localRecorder = null
            throw failure
        } finally {
            local.localOps = null
            local.alphaStack.clear()
        }
    }

    internal fun recordWith(placements: DrawingPlacements?, draw: () -> Unit) {
        if (placements == null) return draw()
        if (mode != RenderMode.NORMAL || trace != null) {
            placements.clear()
            return draw()
        }
        this.placements = placements
        placements.begin()
        try {
            draw()
            placements.finish()
        } catch (failure: Throwable) {
            placements.clear()
            throw failure
        } finally {
            this.placements = null
        }
    }

    internal fun requireRedraw() {
        placements?.requireRedraw()
    }

    internal fun replay(widget: AbstractWidget, drawing: LocalDrawing) {
        check(localOps == null) { "Draw children outside drawLocal" }
        if (isClippedOut()) return
        placements?.watch(widget, drawing)
        val origin = pose.last()
        val clip = currentScissor()
        val opacity = accumulatedAlpha
        for (op in drawing.ops) {
            val alpha = opacity * op.alpha
            val cached = placements?.place(op, origin, clip, commandCounter, alpha)
            if (cached != null) {
                commands.add(cached)
            } else {
                val placed = origin.copy()
                placed.pose().mul(op.pose.pose())
                placed.normal().mul(op.pose.normal())
                commands.add(SubmittedCommand(op.command, placed, clip, commandCounter, alpha, occurrence = occurrence))
            }
        }
    }

    fun pose(): PoseStack2D {
        return pose2D
    }

    fun alpha(): AlphaStack {
        return alphaStack
    }

    fun registerBlurRegion(region: BlurRegion) {
        check(localOps == null) { "Register backdrops in renderInternal, not drawLocal" }
        if (region.radius <= 0f || !region.radius.isFinite() || region.bounds.isEmpty) return
        val clip = currentScissor()
        val area = ScissorRect(region.x, region.y, region.width, region.height)
        val visible = if (clip == null) area else area.intersection(clip) ?: return
        if (viewport.pixels(visible).isEmpty) return
        blurRegions.add(
            region.copy(
                x = visible.left, y = visible.top, width = visible.width, height = visible.height,
                occurrence = occurrence ?: region.occurrence
            )
        )
    }

    fun enableScissor(scissorRect: ScissorRect) {
        check(localOps == null) { "Apply clips in renderInternal, not drawLocal" }
        scissorStack.push(scissorRect)
    }

    fun disableScissor() {
        scissorStack.pop()
    }

    fun clipRect(left: Float, top: Float, right: Float, bottom: Float) {
        enableScissor(ScissorRect.fromLocal(left, top, right, bottom, pose.last().pose()))
    }

    fun currentScissor(): ScissorRect? = scissorStack.peek()

    fun isClippedOut(): Boolean = scissorStack.peek()?.isEmpty == true

    val accumulatedAlpha: Float
        get() = alphaStack.peek()

    fun clear() {
        commands.clear()
        alphaStack.clear()
        blurRegions.clear()
    }

    companion object {
        fun maxScale(matrix: Matrix4f): Float {
            val axisX = sqrt(matrix.m00() * matrix.m00() + matrix.m10() * matrix.m10())
            val axisY = sqrt(matrix.m01() * matrix.m01() + matrix.m11() * matrix.m11())
            return max(axisX, axisY)
        }
    }

    inner class PoseStack2D {
        fun translate(x: Float, y: Float) {
            pose.translate(x, y, 0f)
        }

        fun scale(x: Float, y: Float) {
            pose.scale(x, y, 1f)
        }

        fun mulPose(by: Quaternionfc) {
            pose.mulPose(Quaternionf(by))
        }

        fun pushPose() {
            pose.pushPose()
        }

        fun popPose() {
            pose.popPose()
        }

        fun last(): PoseStack.Pose {
            return pose.last()
        }
    }

    class AlphaStack {
        private val stack = ArrayDeque<Float>()

        init {
            stack.push(1.0f)
        }

        fun push(alpha: Float) {
            stack.push(peek() * alpha)
        }

        fun pop() {
            if (stack.size > 1) stack.pop()
        }

        fun peek(): Float {
            val value = stack.peek()
            return value ?: 1.0f
        }

        fun clear() {
            stack.clear()
            stack.push(1.0f)
        }
    }

    class ScissorStack {
        private val stack = ArrayDeque<ScissorRect>()

        fun push(scissor: ScissorRect) {
            val currentScissor = stack.peekLast()
            val result = when {
                currentScissor == null -> scissor
                scissor.encompasses(currentScissor) -> currentScissor
                else -> scissor.intersection(currentScissor) ?: ScissorRect.empty()
            }
            stack.addLast(result)
        }

        fun pop() {
            check(!stack.isEmpty()) { "Scissor stack underflow" }
            stack.removeLast()
        }

        fun peek(): ScissorRect? {
            return stack.peekLast()
        }
    }
}

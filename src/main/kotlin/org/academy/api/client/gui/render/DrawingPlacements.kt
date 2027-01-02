package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.command.hasStableGeometry
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.academy.api.client.gui.widget.*
import org.joml.Matrix3f
import org.joml.Matrix4f

internal class DrawingPlacements {
    private class Dependency(val widget: AbstractWidget, val drawing: LocalDrawing)

    private class Branch {
        var nodeId = 0L
        var mount = 0L
        var generation = 0L
        val pose = Matrix4f()
        val normal = Matrix3f()
        var clip: ScissorRect? = null
        var alpha = 0f
        var commandIndex = 0
        var first = 0
        var end = 0
        var firstDependency = 0
        var endDependency = 0
        var endBranch = 0
    }

    private val entries = ArrayList<SubmittedCommand>()
    private val dependencies = ArrayList<Dependency>()
    private val branches = ArrayList<Branch>()
    private val matrix = Matrix4f()
    private val normal = Matrix3f()
    private var cursor = 0
    private var dependencyCursor = 0
    private var branchCursor = 0
    private var hits = 0
    private var redraws = 0

    val isStatic get() = redraws == 0
    val canReuseFrame get() = isStatic && validDependencies(0, dependencies.size)

    fun clear() {
        entries.clear()
        dependencies.clear()
        branches.clear()
        begin()
    }

    fun begin() {
        cursor = 0
        dependencyCursor = 0
        branchCursor = 0
        hits = 0
        redraws = 0
    }

    fun requireRedraw() {
        redraws++
    }

    fun watch(widget: AbstractWidget, drawing: LocalDrawing) {
        if (widget.background == null && widget.foreground == null && widget !is ImageWidget) return
        if (dependencyCursor == LIMIT) return requireRedraw()
        val previous = dependencies.getOrNull(dependencyCursor)
        if (previous == null) dependencies.add(Dependency(widget, drawing))
        else if (previous.widget !== widget || previous.drawing !== drawing) {
            dependencies[dependencyCursor] = Dependency(widget, drawing)
        }
        dependencyCursor++
    }

    private fun validDependencies(start: Int, end: Int): Boolean {
        for (i in start until end) {
            val dependency = dependencies[i]
            if (!dependency.widget.canReuseDrawing(dependency.drawing)) return false
        }
        return true
    }

    fun draw(canvas: Canvas, widget: Widget) {
        if (widget !is AbstractWidget || widget.javaClass !in reusableTypes || widget.bypassRenderCache ||
            widget is LinearLayoutWidget && widget.boundedRowHeight > 0f
        ) {
            requireRedraw()
            widget.render(canvas)
            return
        }
        if (widget !is AbstractWidgetContainer || branchCursor == LIMIT) {
            widget.render(canvas)
            return
        }
        val branch = branches.getOrNull(branchCursor) ?: Branch().also(branches::add)
        branchCursor++
        val origin = canvas.pose().last()
        val index = canvas.commandCounter
        if (branch.nodeId == widget.nodeId && branch.mount == widget.mountGeneration &&
            branch.generation == widget.renderGeneration && branch.commandIndex == index &&
            branch.first == cursor && branch.firstDependency == dependencyCursor &&
            branch.alpha == canvas.accumulatedAlpha && branch.clip == canvas.currentScissor() &&
            branch.pose == origin.pose() && branch.normal == origin.normal() &&
            validDependencies(dependencyCursor, branch.endDependency)
        ) {
            val count = branch.end - cursor
            while (cursor < branch.end) canvas.commands.add(entries[cursor++])
            hits += count
            dependencyCursor = branch.endDependency
            branchCursor = branch.endBranch
            UiSampleWindow.count("reusedBranches", 1)
            UiSampleWindow.count("branchCommands", count)
            return
        }
        val before = redraws
        val regions = canvas.blurRegions.size
        val generation = widget.renderGeneration
        branch.nodeId = 0L
        branch.first = cursor
        branch.firstDependency = dependencyCursor
        widget.render(canvas)
        if (before != redraws || regions != canvas.blurRegions.size || cursor == branch.first ||
            cursor - branch.first != canvas.commandCounter - index || generation != widget.renderGeneration
        ) return
        branch.nodeId = widget.nodeId
        branch.mount = widget.mountGeneration
        branch.generation = generation
        branch.pose.set(origin.pose())
        branch.normal.set(origin.normal())
        branch.alpha = canvas.accumulatedAlpha
        branch.clip = canvas.currentScissor()
        branch.commandIndex = index
        branch.end = cursor
        branch.endDependency = dependencyCursor
        branch.endBranch = branchCursor
    }

    fun place(
        op: LocalDrawing.Op,
        origin: PoseStack.Pose,
        clip: ScissorRect?,
        index: Int,
        alpha: Float
    ): SubmittedCommand? {
        if (cursor >= LIMIT || op.command !is TextBlobRecord && !op.command.hasStableGeometry()) {
            requireRedraw()
            return null
        }
        val prior = entries.getOrNull(cursor)
        origin.pose().mul(op.pose.pose(), matrix)
        origin.normal().mul(op.pose.normal(), normal)
        if (prior != null && prior.command === op.command && prior.commandIndex == index &&
            prior.alphaMul == alpha && prior.scissorRect == clip && prior.pose.pose() == matrix && prior.pose.normal() == normal
        ) {
            hits++
            cursor++
            return prior
        }
        val placed = origin.copy()
        placed.pose().set(matrix)
        placed.normal().set(normal)
        val result = SubmittedCommand(op.command, placed, clip, index, alpha)
        if (prior == null) entries.add(result) else entries[cursor] = result
        cursor++
        return result
    }

    fun finish() {
        if (cursor < entries.size) entries.subList(cursor, entries.size).clear()
        if (dependencyCursor < dependencies.size) dependencies.subList(dependencyCursor, dependencies.size).clear()
        if (branchCursor < branches.size) branches.subList(branchCursor, branches.size).clear()
        UiSampleWindow.count("reusedPlacements", hits)
    }

    companion object {
        const val LIMIT = 4096
        private val reusableTypes = setOf(
            FrameLayoutWidget::class.java, LinearLayoutWidget::class.java, ScrollPanelWidget::class.java,
            AnchorLayoutWidget::class.java, AspectLayoutWidget::class.java, DockLayoutWidget::class.java,
            GridLayoutWidget::class.java, PagerLayoutWidget::class.java, StackLayoutWidget::class.java,
            WrapLayoutWidget::class.java, ButtonWidget::class.java, RadioButtonWidget::class.java,
            RadioGroupWidget::class.java, EmptyWidget::class.java, FillWidget::class.java,
            TextWidget::class.java, TextInputWidget::class.java, ProgressBarWidget::class.java,
            ImageWidget::class.java, CircleImageWidget::class.java, BlurPanelWidget::class.java
        )
    }
}

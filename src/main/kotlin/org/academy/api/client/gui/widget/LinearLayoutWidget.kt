package org.academy.api.client.gui.widget

import org.academy.api.client.gui.event.ScrollEvent
import org.academy.AcademyCraft
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.InputEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.RenderMode
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

open class LinearLayoutWidget : AbstractWidgetContainer() {
    internal override val supportsChildLayout get() = true

    var orientation: Orientation = Orientation.VERTICAL
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }
    var spacing: Float = 0f
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }
    protected var weightSum: Float = -1.0f
    protected var gravity: Int = Gravity.START or Gravity.TOP
    private var totalLength = 0f
    var boundedRowHeight: Float = 0f
        set(value) {
            require(value.isFinite() && value >= 0f)
            if (field == value) return
            if (value == 0f) {
                for (row in children.values) if (row is AbstractWidget) row.rowCacheOwner?.remove(row)
            }
            field = value
            requestLayout()
        }
    var targetedMouseMove: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }
    private var rowIndex: List<AbstractWidget>? = null

    internal override fun onChildPlacementChanged() {
        rowIndex = null
    }

    override fun requestLayout() {
        super.requestLayout()
        if (!hasPendingChildLayout) rowIndex = null
    }

    override fun onLayout() {
        if (partialLayout != null) {
            forEachVisibleLayoutChild { child, _ ->
                child.layout(child.x, child.y, child.x + child.measuredWidth, child.y + child.measuredHeight)
            }
            return
        }
        if (orientation == Orientation.VERTICAL) {
            layoutVertical()
        } else {
            layoutHorizontal()
        }
        rowIndex = buildRowIndex()
    }

    private fun buildRowIndex(): List<AbstractWidget>? {
        if (boundedRowHeight == 0f && !targetedMouseMove) return null
        if (orientation != Orientation.VERTICAL || parent !is ScrollPanelWidget || spacing != 0f || children.isEmpty()) {
            return null
        }
        val rows = ArrayList<AbstractWidget>(children.size)
        val first = children.values.first()
        val step = first.height
        if (step <= 0f || !step.isFinite() || boundedRowHeight != 0f && step != boundedRowHeight) return null
        for (row in children.values) {
            if (row !is AbstractWidget || !row.isVisible() || row.height != step || row.y != first.y + rows.size * step ||
                row.translationX != 0f || row.translationY != 0f || row.scaleX != 1f || row.scaleY != 1f ||
                row.rotation != 0f || row is WidgetContainer && !row.clipChildren
            ) return null
            val lp = row.layoutParams
            if (lp.marginTop != 0f || lp.marginBottom != 0f || lp.marginLeft != 0f || lp.marginRight != 0f) return null
            rows.add(row)
        }
        return rows
    }

    override fun renderChildren(context: Canvas) {
        if (boundedRowHeight == 0f || AcademyCraft.DEBUG_UI) {
            super.renderChildren(context)
            return
        }
        val budget = rowCacheBudget
        val rows = rowIndex
        val clip = context.currentScissor()
        val pose = context.pose().last().pose()
        if (rows == null || clip == null || !clipChildren || parent !is ScrollPanelWidget ||
            context.mode == RenderMode.REFERENCE || !pose.isFinite ||
            pose.m01() != 0f || pose.m10() != 0f || pose.m00() == 0f || pose.m11() == 0f
        ) {
            for (row in children.values) {
                renderChild(context, row)
                if (row is AbstractWidget) {
                    if (context.mode == RenderMode.REFERENCE) {
                        row.rowCacheOwner?.remove(row)
                        row.discardDrawing()
                    } else {
                        budget.touch(row)
                        budget.trim()
                    }
                }
            }
            return
        }
        val viewport = context.viewport
        val pixels = viewport.pixels(clip)
        if (pixels.isEmpty) return
        val firstY = rows.first().y
        fun rowAt(pixel: Int) = ((viewport.logicalY(pixel) - pose.m31()) / pose.m11() - firstY) / boundedRowHeight
        val a = rowAt(pixels.top)
        val b = rowAt(pixels.bottom)
        val start = floor(minOf(a, b)).toInt().coerceIn(0, rows.size)
        val end = ceil(maxOf(a, b)).toInt().coerceIn(0, rows.size)
        UiSampleWindow.count("rowVisits", end - start)
        for (index in start until end) {
            val row = rows[index]
            renderChild(context, row)
            budget.touch(row)
        }
        budget.trim()
    }

    override fun pointerCandidates(mouseX: Double, mouseY: Double): List<Widget>? {
        if (!targetedMouseMove || !clipChildren || parent !is ScrollPanelWidget) return null
        val rows = rowIndex ?: return null
        val local = localPointer(mouseX, mouseY) ?: return emptyList()
        val first = rows.first()
        val index = floor((local.y - first.y) / first.height).toInt()
        return listOfNotNull(rows.getOrNull(index))
    }

    override fun eventChildren(event: InputEvent): List<Widget>? {
        if (event is ScrollEvent) return if (boundedRowHeight > 0f) pointerCandidates(event.x, event.y) else null
        if (event !is MouseEvent) return null
        return when (event.type) {
            EventType.MOUSE_MOVED -> pointerCandidates(event.x, event.y)
            EventType.MOUSE_PRESSED ->
                if (boundedRowHeight > 0f) pointerCandidates(event.x, event.y) else null

            else -> null
        }
    }

    override fun generateDefaultLayoutParams(): WidgetContainer.LayoutParams {
        if (orientation == Orientation.HORIZONTAL) {
            return LayoutParams().sizeMode(SizeMode.WRAP_CONTENT, SizeMode.WRAP_CONTENT)
        } else if (orientation == Orientation.VERTICAL) {
            return LayoutParams().sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
        }
        return LayoutParams()
    }

    override fun generateLayoutParams(p: WidgetContainer.LayoutParams): LayoutParams {
        return LayoutParams(p)
    }

    override fun checkLayoutParams(p: WidgetContainer.LayoutParams): Boolean {
        return p is LayoutParams
    }

    override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        val changed = partialLayout
        if (changed != null) {
            if (changed.all { it.canKeepAllocation(widthMeasureSpec, heightMeasureSpec) } &&
                changed.all { it.remeasureAtFixedSize() }
            ) return
            requireFullLayout()
        }
        if (orientation == Orientation.VERTICAL) {
            measureVertical(widthMeasureSpec, heightMeasureSpec)
        } else {
            measureHorizontal(widthMeasureSpec, heightMeasureSpec)
        }
    }

    private fun AbstractWidget.canKeepAllocation(widthSpec: MeasureSpec, heightSpec: MeasureSpec): Boolean {
        if (this !is AbstractWidgetContainer || !hasPendingChildLayout || !isVisible() || !measuredExactly) return false
        val lp = layoutParams
        return lp.widthMode.isDefinite(widthSpec) && lp.heightMode.isDefinite(heightSpec)
    }

    private fun SizeMode.isDefinite(spec: MeasureSpec) =
        this == SizeMode.FIXED || this != SizeMode.WRAP_CONTENT && spec.mode == MeasureSpec.Mode.EXACTLY

    fun measureVertical(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        measureAlongAxis(false, widthMeasureSpec, heightMeasureSpec)
    }

    fun measureHorizontal(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        measureAlongAxis(true, widthMeasureSpec, heightMeasureSpec)
    }

    private fun measureAlongAxis(horizontal: Boolean, widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        val mainSpec = if (horizontal) widthMeasureSpec else heightMeasureSpec
        val crossSpec = if (horizontal) heightMeasureSpec else widthMeasureSpec

        totalLength = 0f
        var maxCross = 0.0f
        var totalWeight = 0.0f
        var visibleChildCount = 0
        var hasMatchParentCross = false
        val containerLp = layoutParams

        for (child in children.values) {
            if (!child.isVisible()) continue
            visibleChildCount++
            val lp = child.layoutParams as LayoutParams
            totalWeight += lp.weight
            if (lp.crossMode(horizontal) == SizeMode.MATCH_PARENT) hasMatchParentCross = true
            measureChild(child, widthMeasureSpec, heightMeasureSpec)
            totalLength += child.measuredMain(horizontal) + lp.mainStartMargin(horizontal) + lp.mainEndMargin(horizontal)
            maxCross = max(
                maxCross,
                child.measuredCross(horizontal) + lp.crossStartMargin(horizontal) + lp.crossEndMargin(horizontal)
            )
        }

        if (visibleChildCount > 0) {
            totalLength += (visibleChildCount - 1) * spacing
        }
        totalLength += containerLp.mainPaddingStart(horizontal) + containerLp.mainPaddingEnd(horizontal)
        maxCross += containerLp.crossPaddingStart(horizontal) + containerLp.crossPaddingEnd(horizontal)

        val finalMain: Float = resolveSize(totalLength, mainSpec)
        val remainingSpace = finalMain - totalLength

        if (remainingSpace != 0f && totalWeight > 0) {
            val actualWeightSum = if (weightSum > 0) weightSum else totalWeight
            totalLength = 0f
            maxCross = 0f
            var finalVisibleChildCount = 0

            for (child in children.values) {
                if (!child.isVisible()) continue
                val lp = child.layoutParams as LayoutParams
                if (lp.weight > 0) {
                    val share = remainingSpace * lp.weight / actualWeightSum
                    val childMain = child.measuredMain(horizontal) + share
                    val childMainSpec = MeasureSpec(MeasureSpec.Mode.EXACTLY, max(0f, childMain))
                    val childCrossSpec: MeasureSpec = getChildMeasureSpec(
                        crossSpec,
                        containerLp.crossPaddingStart(horizontal) + containerLp.crossPaddingEnd(horizontal) +
                                lp.crossStartMargin(horizontal) + lp.crossEndMargin(horizontal),
                        lp.crossSize(horizontal), lp.crossMode(horizontal)
                    )
                    child.measureWithAxis(horizontal, childMainSpec, childCrossSpec)
                }
                totalLength += child.measuredMain(horizontal) + lp.mainStartMargin(horizontal) + lp.mainEndMargin(
                    horizontal
                )
                maxCross = max(
                    maxCross,
                    child.measuredCross(horizontal) + lp.crossStartMargin(horizontal) + lp.crossEndMargin(horizontal)
                )
                finalVisibleChildCount++
            }

            if (finalVisibleChildCount > 0) {
                totalLength += (finalVisibleChildCount - 1) * spacing
            }
            totalLength += containerLp.mainPaddingStart(horizontal) + containerLp.mainPaddingEnd(horizontal)
            maxCross += containerLp.crossPaddingStart(horizontal) + containerLp.crossPaddingEnd(horizontal)
        }

        val finalCross: Float = resolveSize(maxCross, crossSpec)
        if (hasMatchParentCross && crossSpec.mode != MeasureSpec.Mode.UNSPECIFIED) {
            val innerCross =
                finalCross - containerLp.crossPaddingStart(horizontal) - containerLp.crossPaddingEnd(horizontal)
            for (child in children.values) {
                if (!child.isVisible()) continue
                val lp = child.layoutParams as LayoutParams
                if (lp.crossMode(horizontal) == SizeMode.MATCH_PARENT) {
                    val childTargetCross = innerCross - lp.crossStartMargin(horizontal) - lp.crossEndMargin(horizontal)
                    val childCrossSpec = MeasureSpec(MeasureSpec.Mode.EXACTLY, max(0f, childTargetCross))
                    val childMainSpec = MeasureSpec(MeasureSpec.Mode.EXACTLY, child.measuredMain(horizontal))
                    child.measureWithAxis(horizontal, childMainSpec, childCrossSpec)
                }
            }
        }

        if (horizontal) {
            setMeasuredDimension(finalMain, finalCross)
        } else {
            setMeasuredDimension(finalCross, finalMain)
        }
    }

    fun layoutVertical() {
        val containerLp = layoutParams
        val paddingLeft = containerLp.paddingLeft
        val paddingTop = containerLp.paddingTop
        val paddingBottom = containerLp.paddingBottom
        val paddingRight = containerLp.paddingRight

        var currentY = paddingTop

        val majorGravity = gravity and Gravity.VERTICAL_GRAVITY_MASK
        if (majorGravity == Gravity.BOTTOM) {
            currentY += height - paddingTop - paddingBottom - totalLength
        } else if (majorGravity == Gravity.CENTER_VERTICAL) {
            currentY += (height - paddingTop - paddingBottom - totalLength) / 2.0f
        }

        val availableWidth = width - paddingLeft - paddingRight
        var first = true

        forEachVisibleLayoutChild { child, _ ->
            val childLp = child.layoutParams as LayoutParams
            val childWidth = child.measuredWidth
            val childHeight = child.measuredHeight

            var childGravity = childLp.gravity
            if (childGravity < 0) {
                childGravity = gravity
            }

            val horizontalGravity = childGravity and Gravity.HORIZONTAL_GRAVITY_MASK
            var childLeft = paddingLeft + childLp.marginLeft
            if (horizontalGravity == Gravity.CENTER_HORIZONTAL) {
                childLeft += (availableWidth - childWidth - childLp.marginLeft - childLp.marginRight) / 2.0f
            } else if (horizontalGravity == Gravity.RIGHT) {
                childLeft = width - paddingRight - childWidth - childLp.marginRight
            }

            if (!first) currentY += spacing
            val childTop = currentY + childLp.marginTop
            child.layout(childLeft, childTop, childLeft + childWidth, childTop + childHeight)

            currentY += childHeight + childLp.marginTop + childLp.marginBottom
            first = false
        }
    }

    fun layoutHorizontal() {
        val containerLp = layoutParams
        val paddingLeft = containerLp.paddingLeft
        val paddingTop = containerLp.paddingTop
        val paddingBottom = containerLp.paddingBottom
        val paddingRight = containerLp.paddingRight

        var currentX = paddingLeft

        val majorGravity = gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        if (majorGravity == Gravity.RIGHT) {
            currentX += width - paddingLeft - paddingRight - totalLength
        } else if (majorGravity == Gravity.CENTER_HORIZONTAL) {
            currentX += (width - paddingLeft - paddingRight - totalLength) / 2.0f
        }

        val availableHeight = height - paddingTop - paddingBottom
        var first = true

        forEachVisibleLayoutChild { child, _ ->
            if (!first) currentX += spacing

            val childLp = child.layoutParams as LayoutParams
            val childWidth = child.measuredWidth
            val childHeight = child.measuredHeight

            var childGravity = childLp.gravity
            if (childGravity < 0) {
                childGravity = gravity
            }

            val verticalGravity = childGravity and Gravity.VERTICAL_GRAVITY_MASK
            var childTop = paddingTop + childLp.marginTop
            if (verticalGravity == Gravity.CENTER_VERTICAL) {
                childTop += (availableHeight - childHeight - childLp.marginTop - childLp.marginBottom) / 2.0f
            } else if (verticalGravity == Gravity.BOTTOM) {
                childTop = height - paddingBottom - childHeight - childLp.marginBottom
            }

            val childLeft = currentX + childLp.marginLeft
            child.layout(childLeft, childTop, childLeft + childWidth, childTop + childHeight)

            currentX += childWidth + childLp.marginLeft + childLp.marginRight
            first = false
        }
    }

    fun setGravity(gravity: Int): LinearLayoutWidget {
        if (this.gravity != gravity) {
            this.gravity = gravity
            requestLayout()
        }
        return this
    }

    fun getLayoutGravity(): Int = gravity

    fun setWeightSum(weightSum: Float): LinearLayoutWidget {
        if (this.weightSum != weightSum) {
            this.weightSum = weightSum
            requestLayout()
        }
        return this
    }

    fun getLayoutWeightSum(): Float = weightSum

    class LayoutParams : WidgetContainer.LayoutParams {
        constructor()

        constructor(source: WidgetContainer.LayoutParams) : super(source)

        override fun weight(weight: Float): LayoutParams {
            this.weight = weight
            return this
        }
    }
}

private fun WidgetContainer.LayoutParams.crossMode(horizontal: Boolean): SizeMode =
    if (horizontal) heightMode else widthMode

private fun WidgetContainer.LayoutParams.crossSize(horizontal: Boolean): Float =
    if (horizontal) height else width

private fun WidgetContainer.LayoutParams.mainStartMargin(horizontal: Boolean): Float =
    if (horizontal) marginLeft else marginTop

private fun WidgetContainer.LayoutParams.mainEndMargin(horizontal: Boolean): Float =
    if (horizontal) marginRight else marginBottom

private fun WidgetContainer.LayoutParams.crossStartMargin(horizontal: Boolean): Float =
    if (horizontal) marginTop else marginLeft

private fun WidgetContainer.LayoutParams.crossEndMargin(horizontal: Boolean): Float =
    if (horizontal) marginBottom else marginRight

private fun WidgetContainer.LayoutParams.mainPaddingStart(horizontal: Boolean): Float =
    if (horizontal) paddingLeft else paddingTop

private fun WidgetContainer.LayoutParams.mainPaddingEnd(horizontal: Boolean): Float =
    if (horizontal) paddingRight else paddingBottom

private fun WidgetContainer.LayoutParams.crossPaddingStart(horizontal: Boolean): Float =
    if (horizontal) paddingTop else paddingLeft

private fun WidgetContainer.LayoutParams.crossPaddingEnd(horizontal: Boolean): Float =
    if (horizontal) paddingBottom else paddingRight

private fun Widget.measuredMain(horizontal: Boolean): Float =
    if (horizontal) measuredWidth else measuredHeight

private fun Widget.measuredCross(horizontal: Boolean): Float =
    if (horizontal) measuredHeight else measuredWidth

private fun Widget.measureWithAxis(horizontal: Boolean, mainSpec: MeasureSpec, crossSpec: MeasureSpec) {
    if (horizontal) {
        measure(mainSpec, crossSpec)
    } else {
        measure(crossSpec, mainSpec)
    }
}

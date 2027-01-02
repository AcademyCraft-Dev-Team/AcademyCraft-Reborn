package org.academy.api.client.gui.widget

import kotlin.math.max
import net.minecraft.util.FastColor.ARGB32
import org.academy.AcademyCraft
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.InputEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.text.model.TextShapingOptions
import org.academy.api.client.gui.text.record.TextPainter
import java.util.*

abstract class AbstractWidgetContainer : AbstractWidget(), WidgetContainer {
    protected val protectedChildren: MutableMap<String, Widget> = LinkedHashMap()
    override val children: Map<String, Widget> get() = protectedChildren

    protected val dirtyChildrenSet: MutableSet<Widget> = linkedSetOf()
    override val dirtyChildren: Set<Widget> get() = dirtyChildrenSet

    private var rootRowCache: RowCacheBudget? = null
    val rowCacheBudget: RowCacheBudget
        get() = (parent as? AbstractWidgetContainer)?.rowCacheBudget
            ?: rootRowCache ?: RowCacheBudget().also { rootRowCache = it }

    internal override fun discardDrawing() {
        super.discardDrawing()
        for (child in children.values) (child as? AbstractWidget)?.discardDrawing()
    }

    private val debugTextPainter = TextPainter()

    override var isLayoutDirty: Boolean = true
        get() = field || fontMetricsChanged
        protected set

    internal open val supportsChildLayout get() = false
    private var pendingLayout: MutableSet<AbstractWidget>? = null
    internal val hasPendingChildLayout get() = pendingLayout != null
    internal var partialLayout: List<AbstractWidget>? = null
        private set

    internal fun requestChildLayout(child: AbstractWidget) {
        if (isMeasureForced) {
            pendingLayout?.add(child)
            return
        }
        if (supportsChildLayout && !isLayoutDirty) {
            pendingLayout = Collections.newSetFromMap(IdentityHashMap<AbstractWidget, Boolean>(1)).apply { add(child) }
        }
        requestLayout()
    }

    internal override fun performMeasure(width: MeasureSpec, height: MeasureSpec, reuseLayout: Boolean) {
        val pending = pendingLayout
        pendingLayout = null
        partialLayout = when {
            !reuseLayout || pending == null || pending.size == children.size -> null
            pending.size == 1 -> listOf(pending.first())
            else -> pending.sortedBy { it.layoutOrder }
        }
        super.performMeasure(width, height, reuseLayout)
    }

    internal fun requireFullLayout() {
        partialLayout = null
    }

    internal inline fun forEachVisibleLayoutChild(place: (Widget, Int) -> Unit) {
        val changed = partialLayout
        if (changed == null) {
            var index = 0
            for (child in children.values) {
                if (!child.isVisible()) continue
                if (child is AbstractWidget) child.layoutOrder = index
                place(child, index++)
            }
        } else {
            for (child in changed) {
                if (child.parent === this && child.isVisible()) place(child, child.layoutOrder)
            }
        }
    }

    override var clipChildren: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }

    override var isFocused: Boolean
        get() = super.isFocused
        set(focused) {
            super.isFocused = focused
            val fC = focusedChild
            if (!focused && fC != null) {
                fC.isFocused = false
                focusedChild = null
            }
        }

    override var focusedChild: Widget? = null
        set(child) {
            if (child == null) {
                field?.isFocused = false
                field = null
                return
            }
            val cP = child.parent
            if (cP !== this) {
                if (cP is WidgetContainer) cP.focusedChild = child
                return
            }

            if (field === child) {
                if (!child.isFocused) {
                    child.isFocused = true
                }
                return
            }

            field?.isFocused = false

            field = child

            if (field != null) {
                field!!.isFocused = true
                if (parent is WidgetContainer) parent!!.focusedChild = this
            }
        }
    override var hoveredWidget: Widget? = null
        protected set
    protected var gestureTarget: Widget? = null
    private var gestureButton = -1
    private var cancelledButton = -1
    private var pointerGeneration = 0L

    private fun dropCapture() {
        if (gestureTarget != null) cancelledButton = gestureButton
        gestureTarget = null
        gestureButton = -1
    }

    override fun cancelPointerCapture() = cancelPointer()

    internal override fun cancelPointer() {
        clearPointerCapture()
        super.cancelPointer()
    }

    protected fun clearHoveredPath() {
        var current = hoveredWidget
        hoveredWidget = null
        while (current != null && current !== this) {
            current.isHovered = false
            if (current is AbstractWidgetContainer) current.hoveredWidget = null
            current = current.parent
        }
    }

    protected fun clearPointerCapture() {
        clearHoveredPath()
        pointerGeneration++
        dropCapture()
        for (child in children.values) (child as? AbstractWidget)?.cancelPointer()
    }

    private fun renderDebugLayoutBounds(widget: Widget, context: Canvas) {
        var outlineColor = -0x10000
        if (widget.isFocused) outlineColor = -0xff0100
        else if (widget.isHovered) outlineColor = -0xffff01

        val red = ARGB32.red(outlineColor) / 255.0f
        val green = ARGB32.green(outlineColor) / 255.0f
        val blue = ARGB32.blue(outlineColor) / 255.0f
        val alpha = 0.8f
        val thickness = 0.5f

        val width = widget.width
        val height = widget.height

        context.submit(FillRectDrawCommand(width, thickness, red, green, blue, alpha))
        context.pose().pushPose()
        context.pose().translate(0f, height - thickness)
        context.submit(FillRectDrawCommand(width, thickness, red, green, blue, alpha))
        context.pose().popPose()
        context.submit(FillRectDrawCommand(thickness, height, red, green, blue, alpha))
        context.pose().pushPose()
        context.pose().translate(width - thickness, 0f)
        context.submit(FillRectDrawCommand(thickness, height, red, green, blue, alpha))
        context.pose().popPose()

        if (widget.isHovered) renderDebugInfo(widget, context)
    }

    private fun renderDebugInfo(widget: Widget, context: Canvas) {
        val namePart = if (widget.name.isEmpty()) "" else "'${widget.name}'"
        val infoText = "[${widget.javaClass.simpleName}] $namePart\n" +
                "Pos: (${"%.1f".format(widget.getAbsoluteX())}, ${"%.1f".format(widget.getAbsoluteY())}) " +
                "Size: (${"%.1f".format(widget.width)}, ${"%.1f".format(widget.height)}) " +
                "Alpha: ${"%.2f".format(widget.getAbsoluteAlpha())}"

        val fontSize = 6f
        val padding = 2f

        val textWidth = TextWidget.getTextWidth(infoText, fontSize)
        val textHeight = TextWidget.getTextHeight(infoText, fontSize)

        val textRed = 1f
        val textGreen = 1f
        val textBlue = 1f
        val textAlpha = 0.82f
        val backRed = 0f
        val backGreen = 0f
        val backBlue = 0f
        val backAlpha = 0.56f

        context.pose().pushPose()
        context.pose().translate(padding, padding)

        context.submit(
            FillRectDrawCommand(
                textWidth + padding * 2,
                textHeight + padding * 2,
                backRed, backGreen, backBlue, backAlpha
            )
        )

        context.pose().pushPose()
        context.pose().translate(padding, padding)
        debugTextPainter.draw(
            context, infoText, fontSize,
            textRed, textGreen, textBlue, TextShapingOptions.DEFAULT,
            0f, 0f, 1f, textAlpha
        )
        context.pose().popPose()

        context.pose().popPose()
    }

    protected open fun findTopWidgetAt(mouseX: Double, mouseY: Double): Widget? {
        val childrenList = pointerCandidates(mouseX, mouseY) ?: ArrayList(children.values).also { it.reverse() }

        for (child in childrenList) {
            if (!child.isVisible() || !child.isAbsoluteEnabled()) {
                continue
            }
            if (child.isMouseOver(mouseX, mouseY)) {
                if (child is AbstractWidgetContainer) {
                    val nestedChild = child.findTopWidgetAt(mouseX, mouseY)
                    return nestedChild ?: child
                } else {
                    return child
                }
            }
        }

        if (isMouseOver(mouseX, mouseY)) {
            return this
        }

        return null
    }

    protected open fun pointerCandidates(mouseX: Double, mouseY: Double): List<Widget>? = null

    protected open fun eventChildren(event: InputEvent): List<Widget>? = null

    override fun requestLayout() {
        if (isMeasureForced) pendingLayout = null
        partialLayout = null
        isLayoutDirty = true
        super.requestLayout()
    }

    internal fun markPlacementChanged() {
        renderGeneration++
        (parent as? AbstractWidgetContainer)?.markPlacementChanged()
    }

    internal open fun onChildPlacementChanged() = Unit

    override fun onChildInvalidated(child: Widget) {
        renderGeneration++
        if (dirtyChildrenSet.add(child)) parent?.onChildInvalidated(this)
    }

    override fun renderPlaced(context: Canvas) {
        if (dirtyChildrenSet.isNotEmpty()) dirtyChildrenSet.clear()
        if (AcademyCraft.DEBUG_UI) renderDebugLayoutBounds(this, context)
        renderInternal(context)
        if (clipChildren && !hasRevealClip) {
            context.clipRect(0f, 0f, width, height)
            try {
                renderChildren(context)
            } finally {
                context.disableScissor()
            }
        } else {
            renderChildren(context)
        }
    }

    protected fun renderChild(context: Canvas, child: Widget) {
        if (!child.isVisible()) return
        context.pose().pushPose()
        try {
            context.pose().translate(child.x, child.y)
            context.pose().translate(child.translationX, child.translationY)
            context.drawWidget(child)
        } finally {
            context.pose().popPose()
        }
    }

    protected open fun renderChildren(context: Canvas) {
        for (child in children.values) renderChild(context, child)

        if (AcademyCraft.DEBUG_UI) {
            for (child in children.values) {
                if (child.isVisible() && child !is WidgetContainer) {
                    context.pose().pushPose()
                    run {
                        context.pose().translate(child.x, child.y)
                        renderDebugLayoutBounds(child, context)
                    }
                    context.pose().popPose()
                }
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        var maxWidth = 0.0f
        var maxHeight = 0.0f

        for (child in children.values) {
            if (!child.isVisible()) continue
            measureChild(child, widthMeasureSpec, heightMeasureSpec)
            val lp = child.layoutParams
            maxWidth = max(maxWidth, child.measuredWidth + lp.marginLeft + lp.marginRight)
            maxHeight = max(maxHeight, child.measuredHeight + lp.marginTop + lp.marginBottom)
        }

        val lp = layoutParams
        maxWidth += lp.paddingLeft + lp.paddingRight
        maxHeight += lp.paddingTop + lp.paddingBottom

        setMeasuredDimension(
            resolveSize(maxWidth, widthMeasureSpec),
            resolveSize(maxHeight, heightMeasureSpec)
        )
    }

    override fun layout(left: Float, top: Float, right: Float, bottom: Float) {
        if (width != right - left || height != bottom - top) requireFullLayout()
        super.layout(left, top, right, bottom)
        if (needsOnLayout) {
            UiSampleWindow.count("containerLayouts", 1)
            onLayout()
        }
        partialLayout = null
        isLayoutDirty = isMeasureForced
    }

    protected open fun onLayout() {
        val lp = layoutParams
        val parentLeft = lp.paddingLeft
        val parentTop = lp.paddingTop
        val parentRight = width - lp.paddingRight
        val parentBottom = height - lp.paddingBottom
        val availableWidth = parentRight - parentLeft
        val availableHeight = parentBottom - parentTop

        for (child in children.values) {
            if (!child.isVisible()) continue

            val childLp = child.layoutParams
            val childWidth = child.measuredWidth
            val childHeight = child.measuredHeight

            var childLeft = parentLeft + childLp.marginLeft
            var childTop = parentTop + childLp.marginTop

            val verticalGravity = childLp.gravity shr Gravity.AXIS_Y_SHIFT and 0x7
            val horizontalGravity = childLp.gravity shr Gravity.AXIS_X_SHIFT and 0x7

            if (horizontalGravity == Gravity.AXIS_SPECIFIED) {
                childLeft += (availableWidth - childWidth - childLp.marginLeft - childLp.marginRight) / 2.0f
            } else if ((horizontalGravity and Gravity.AXIS_PULL_AFTER) != 0) {
                childLeft = parentRight - childWidth - childLp.marginRight
            }

            if (verticalGravity == Gravity.AXIS_SPECIFIED) {
                childTop += (availableHeight - childHeight - childLp.marginTop - childLp.marginBottom) / 2.0f
            } else if ((verticalGravity and Gravity.AXIS_PULL_AFTER) != 0) {
                childTop = parentBottom - childHeight - childLp.marginBottom
            }

            child.layout(childLeft, childTop, childLeft + childWidth, childTop + childHeight)
        }
    }

    protected fun measureChild(child: Widget, parentWidthSpec: MeasureSpec, parentHeightSpec: MeasureSpec) {
        val lp = child.layoutParams
        if (child is AbstractWidget && lp.widthMode == SizeMode.FIXED && lp.heightMode == SizeMode.FIXED) {
            child.measureFixed(lp.width, lp.height)
            return
        }
        val childWidthSpec = getChildMeasureSpec(
            parentWidthSpec,
            layoutParams.paddingLeft + layoutParams.paddingRight + lp.marginLeft + lp.marginRight,
            lp.width,
            lp.widthMode,
            lp.widthPercent
        )
        val childHeightSpec = getChildMeasureSpec(
            parentHeightSpec,
            layoutParams.paddingTop + layoutParams.paddingBottom + lp.marginTop + lp.marginBottom,
            lp.height,
            lp.heightMode,
            lp.heightPercent
        )
        child.measure(childWidthSpec, childHeightSpec)
    }

    override fun dispatchEvent(event: InputEvent) {
        if (!isAbsoluteEnabled() || visibility != Widget.Visibility.VISIBLE) {
            if (gestureTarget != null || hoveredWidget != null) {
                clearPointerCapture()
            }
            return
        }

        if (event is MouseEvent && cancelledButton >= 0 && cancelledButton == event.button) {
            when (event.type) {
                EventType.MOUSE_PRESSED -> cancelledButton = -1
                EventType.MOUSE_DRAGGED, EventType.MOUSE_RELEASED -> {
                    if (event.type == EventType.MOUSE_RELEASED) cancelledButton = -1
                    event.consume()
                    return
                }

                else -> Unit
            }
        }
        val intercepted = onInterceptEvent(event)
        if (!intercepted) {
            if (event.type == EventType.MOUSE_MOVED) {
                val newHoveredWidget = findTopWidgetAt((event as MouseEvent).x, event.y)
                if (hoveredWidget !== newHoveredWidget) {
                    var current = hoveredWidget
                    while (current != null) {
                        if (newHoveredWidget != null && isAncestor(current, newHoveredWidget)) break
                        current.isHovered = false
                        current = current.parent
                    }

                    hoveredWidget = newHoveredWidget

                    current = hoveredWidget
                    while (current != null) {
                        current.isHovered = true
                        current = current.parent
                    }
                }
            }

            val target = gestureTarget
            if (target != null) {
                if (event.type == EventType.MOUSE_RELEASED && (event as MouseEvent).button == gestureButton) {
                    gestureTarget = null
                    gestureButton = -1
                }
                if (target.parent === this && target.isVisible() && target.isAbsoluteEnabled()) {
                    target.dispatchEvent(event)
                } else {
                    dropCapture()
                    (target as? AbstractWidget)?.cancelPointer()
                }
                return
            }

            val childrenList = eventChildren(event) ?: ArrayList(children.values).also { it.reverse() }

            for (child in childrenList) {
                if (!child.isVisible() || !child.isAbsoluteEnabled()) continue

                if (child.parent !== this) continue
                val pointer = pointerGeneration
                val generation = (child as? AbstractWidget)?.mountGeneration
                child.dispatchEvent(event)

                if (event.isConsumed) {
                    if (AcademyCraft.DEBUG_UI) {
                        LOGGER.debug(
                            "[UI Event] Event consumed by child '{}'. Stopping propagation in '{}'.",
                            child.name,
                            name
                        )
                    }
                    if (event.type == EventType.MOUSE_PRESSED) {
                        val button = (event as MouseEvent).button
                        if (pointer != pointerGeneration || child.parent !== this || !child.isVisible() ||
                            !child.isAbsoluteEnabled() || generation != (child as? AbstractWidget)?.mountGeneration
                        ) {
                            cancelledButton = button
                            return
                        }
                        gestureTarget = child
                        gestureButton = button
                        focusedChild = if (child.canFocus()) child else this
                    }
                    return
                }
            }
        } else {
            if (hoveredWidget != null) {
                var current = hoveredWidget
                while (current != null && current !== this) {
                    current.isHovered = false
                    current = current.parent
                }
                hoveredWidget = null
            }
        }

        super.dispatchEvent(event)
        if (event.isConsumed && event.type == EventType.MOUSE_PRESSED) {
            focusedChild = this
        }
    }

    private fun isAncestor(ancestor: Widget?, descendant: Widget?): Boolean {
        if (ancestor == null || descendant == null) return false
        var current: Widget? = descendant
        while (current != null) {
            if (current === ancestor) return true
            current = current.parent
        }
        return false
    }

    override fun addChild(name: String, child: Widget) {
        require(!isAncestor(child, this)) { "Cannot add an ancestor as a child" }
        val replaced = protectedChildren[name]
        if (replaced === child) return
        val oldParent = child.parent
        val oldKey = oldParent?.let { parent ->
            checkNotNull(parent.children.entries.firstOrNull { it.value === child }?.key)
        }
        val params = child.layoutParams
        val converted = when {
            params === WidgetContainer.LayoutParams.NONE -> generateDefaultLayoutParams()
            checkLayoutParams(params) -> params
            else -> generateLayoutParams(params)
        }
        check(checkLayoutParams(converted)) { "Invalid child layout parameters" }
        if (oldParent != null && oldKey != null) oldParent.removeChild(oldKey)
        if (replaced != null) {
            try {
                detachChild(replaced)
            } catch (failure: Throwable) {
                protectedChildren.remove(name, replaced)
                requestLayout()
                throw failure
            }
        }
        if (converted !== params || child !is AbstractWidget || child.mountGeneration != 0L) {
            child.layoutParams = converted
        }
        child.parent = this
        child.name = name
        protectedChildren[name] = child
        if (isAttached()) child.dispatchAttached()
        requestLayout()
    }

    override fun removeChild(name: String) {
        val widget = protectedChildren.remove(name) ?: return
        try {
            detachChild(widget)
        } finally {
            requestLayout()
        }
    }

    override fun replaceChild(name: String, child: Widget) = addChild(name, child)

    internal fun releaseChildInput(widget: Widget) {
        var ancestor: AbstractWidgetContainer? = this
        var captured: Widget? = widget
        while (ancestor != null) {
            if (isAncestor(widget, ancestor.hoveredWidget)) {
                ancestor.hoveredWidget = null
                ancestor.isHovered = false
            }
            if (captured != null && ancestor.gestureTarget === captured) {
                ancestor.dropCapture()
                captured = ancestor
            } else {
                captured = null
            }
            ancestor = ancestor.parent as? AbstractWidgetContainer
        }
        if (focusedChild === widget) focusedChild = null
    }

    private fun detachChild(widget: Widget) {
        val failures = UiFailures()
        failures.attempt { releaseChildInput(widget) }
        failures.attempt { (widget as? AbstractWidget)?.cancelPointer() }
        if (widget.isAttached()) failures.attempt(widget::dispatchDetached)
        widget.parent = null
        dirtyChildrenSet.remove(widget)
        failures.throwIfAny()
    }

    override fun clearChildren() {
        val failures = UiFailures()
        for (name in children.keys.toList()) failures.attempt { removeChild(name) }
        requestLayout()
        failures.throwIfAny()
    }

    override fun canFocus(): Boolean {
        return true
    }

    override fun dispatchAttached() {
        super.dispatchAttached()
        for (child in children.values.toList()) {
            if (child.parent === this) child.dispatchAttached()
        }
    }

    override fun dispatchDetached() {
        val failures = UiFailures()
        failures.attempt { clearPointerCapture() }
        failures.attempt { focusedChild = null }
        for (child in children.values.toList()) {
            if (child.parent === this) failures.attempt(child::dispatchDetached)
        }
        failures.attempt { super.dispatchDetached() }
        failures.throwIfAny()
    }

    companion object {
        private val LOGGER = AcademyCraft.getLogger()

        fun getChildMeasureSpec(
            spec: MeasureSpec,
            padding: Float,
            childDimension: Float,
            childMode: SizeMode,
            childPercent: Float
        ): MeasureSpec {
            if (childMode == SizeMode.PERCENT) {
                val specSize = max(0f, spec.size - padding)
                val resultSize = specSize * childPercent.coerceIn(0f, 1f)
                val resultMode =
                    if (spec.mode == MeasureSpec.Mode.EXACTLY) MeasureSpec.Mode.EXACTLY
                    else MeasureSpec.Mode.AT_MOST
                return MeasureSpec(resultMode, resultSize)
            }
            return getChildMeasureSpec(spec, padding, childDimension, childMode)
        }

        fun getChildMeasureSpec(
            spec: MeasureSpec,
            padding: Float,
            childDimension: Float,
            childMode: SizeMode
        ): MeasureSpec {
            val specSize = max(0f, spec.size - padding)

            var resultSize: Float
            var resultMode = MeasureSpec.Mode.UNSPECIFIED

            when (spec.mode) {
                MeasureSpec.Mode.EXACTLY -> {
                    when (childMode) {
                        SizeMode.FIXED -> {
                            resultSize = childDimension
                            resultMode = MeasureSpec.Mode.EXACTLY
                        }

                        SizeMode.MATCH_PARENT -> {
                            resultSize = specSize
                            resultMode = MeasureSpec.Mode.EXACTLY
                        }

                        SizeMode.WRAP_CONTENT -> {
                            resultSize = specSize
                            resultMode = MeasureSpec.Mode.AT_MOST
                        }

                        SizeMode.PERCENT -> {
                            resultSize = specSize * childDimension.coerceIn(0f, 1f)
                            resultMode = MeasureSpec.Mode.EXACTLY
                        }
                    }
                }

                MeasureSpec.Mode.AT_MOST -> {
                    when (childMode) {
                        SizeMode.FIXED -> {
                            resultSize = childDimension
                            resultMode = MeasureSpec.Mode.EXACTLY
                        }

                        SizeMode.MATCH_PARENT -> {
                            resultSize = specSize
                            resultMode = MeasureSpec.Mode.AT_MOST
                        }

                        SizeMode.WRAP_CONTENT -> {
                            resultSize = specSize
                            resultMode = MeasureSpec.Mode.AT_MOST
                        }

                        SizeMode.PERCENT -> {
                            resultSize = specSize * childDimension.coerceIn(0f, 1f)
                            resultMode = MeasureSpec.Mode.AT_MOST
                        }
                    }
                }

                MeasureSpec.Mode.UNSPECIFIED -> {
                    when (childMode) {
                        SizeMode.FIXED -> {
                            resultSize = childDimension
                            resultMode = MeasureSpec.Mode.EXACTLY
                        }

                        SizeMode.MATCH_PARENT -> {
                            resultSize = 0f
                        }

                        SizeMode.WRAP_CONTENT -> {
                            resultSize = 0f
                        }

                        SizeMode.PERCENT -> {
                            resultSize = 0f
                        }
                    }
                }
            }
            return MeasureSpec(resultMode, resultSize)
        }
    }
}

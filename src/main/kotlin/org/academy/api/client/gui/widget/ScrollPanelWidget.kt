package org.academy.api.client.gui.widget

import org.academy.api.client.gui.event.ScrollEvent
import net.minecraft.util.Mth
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.InputEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.util.Chase
import kotlin.math.abs
import kotlin.math.max

open class ScrollPanelWidget(protected val orientation: Orientation? = Orientation.VERTICAL) :
    AbstractWidgetContainer() {
    protected var scrollTargetX: Float = 0f
    protected var scrollTargetY: Float = 0f
    protected var scrollSpeed: Float = 24f
    private var pendingScrollToEnd = false
    private var pointerInside = false
    private var lastMouseX: Double = 0.0
    private var lastMouseY: Double = 0.0
    private var scrollFrameCancel: (() -> Unit)? = null

    val content: Widget? get() = children.values.firstOrNull()

    private val scrollListeners: MutableList<() -> Unit> = ArrayList()

    fun addScrollChangeListener(listener: () -> Unit) {
        scrollListeners.add(listener)
    }

    private fun notifyScrollChanged() {
        if (pointerInside) dispatchEvent(MouseEvent.createMoveEvent(lastMouseX, lastMouseY))
        if (scrollListeners.isEmpty()) return
        for (listener in scrollListeners) listener()
    }

    override fun generateDefaultLayoutParams(): WidgetContainer.LayoutParams {
        return FrameLayoutWidget.LayoutParams()
    }

    override fun generateLayoutParams(p: WidgetContainer.LayoutParams): WidgetContainer.LayoutParams {
        return FrameLayoutWidget.LayoutParams(p)
    }

    override fun checkLayoutParams(p: WidgetContainer.LayoutParams): Boolean {
        return p is FrameLayoutWidget.LayoutParams
    }

    fun setContent(content: Widget?) {
        if (this.content === content) return

        if (content == null) clearChildren() else addChild(children.keys.firstOrNull() ?: "content", content)
    }

    override fun addChild(name: String, child: Widget) {
        check(content == null || children[name] === content || content === child) {
            "Only one direct child is allowed"
        }
        super.addChild(name, child)
    }

    override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        val lp = layoutParams
        var desiredWidth = lp.paddingLeft + lp.paddingRight
        var desiredHeight = lp.paddingTop + lp.paddingBottom

        val content = content
        if (content != null && content.isVisible()) {
            var contentWidthSpec = widthMeasureSpec
            var contentHeightSpec = heightMeasureSpec

            if (orientation == Orientation.VERTICAL) {
                val heightMode = heightMeasureSpec.mode
                if (heightMode == MeasureSpec.Mode.EXACTLY || heightMode == MeasureSpec.Mode.AT_MOST) {
                    contentHeightSpec = MeasureSpec(MeasureSpec.Mode.UNSPECIFIED, 0f)
                }
            } else {
                val widthMode = widthMeasureSpec.mode
                if (widthMode == MeasureSpec.Mode.EXACTLY || widthMode == MeasureSpec.Mode.AT_MOST) {
                    contentWidthSpec = MeasureSpec(MeasureSpec.Mode.UNSPECIFIED, 0f)
                }
            }

            measureChild(content, contentWidthSpec, contentHeightSpec)

            val contentLp = content.layoutParams
            desiredWidth += content.measuredWidth + contentLp.marginLeft + contentLp.marginRight
            desiredHeight += content.measuredHeight + contentLp.marginTop + contentLp.marginBottom
        }

        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onLayout() {
        val content = content
        if (content != null && content.isVisible()) {
            val left = layoutParams.paddingLeft + content.layoutParams.marginLeft
            val top = layoutParams.paddingTop + content.layoutParams.marginTop
            content.layout(left, top, left + content.measuredWidth, top + content.measuredHeight)
        }
        val limitX = maxScrollX
        val limitY = maxScrollY
        super.scrollTo(scrollX.coerceIn(0f, limitX), scrollY.coerceIn(0f, limitY))
        scrollTargetX = scrollTargetX.coerceIn(0f, limitX)
        scrollTargetY = scrollTargetY.coerceIn(0f, limitY)
        if (pendingScrollToEnd) {
            pendingScrollToEnd = false
            if (orientation == Orientation.HORIZONTAL) scrollTargetX = limitX
            else scrollTargetY = limitY
        }
        updateScrollFrames()
        notifyScrollChanged()
    }

    override fun dispatchEvent(event: InputEvent) {
        if (event is ScrollEvent && !isMouseOver(event.x, event.y)) return
        if (!isAbsoluteEnabled() || !isVisible()) return

        if (event is MouseEvent && event.type == EventType.MOUSE_MOVED) {
            lastMouseX = event.x
            lastMouseY = event.y
            pointerInside = isMouseOver(event.x, event.y)
        }
        if (event is MouseEvent && !isMouseOver(event.x, event.y)) {
            clearHoveredPath()
            isHovered = false
            if (gestureTarget != null) super.dispatchEvent(event)
            return
        }

        super.dispatchEvent(event)
    }

    val maxScroll: Float
        get() = if (orientation == Orientation.HORIZONTAL) maxScrollX else maxScrollY

    private val maxScrollX: Float
        get() = maxScrollAlong(horizontal = true)

    private val maxScrollY: Float
        get() = maxScrollAlong(horizontal = false)

    private fun maxScrollAlong(horizontal: Boolean): Float {
        val content = content ?: return 0f
        if (!content.isVisible()) return 0f
        val lp = layoutParams
        val contentLp = content.layoutParams
        val contentSize = if (horizontal) {
            content.width + contentLp.marginLeft + contentLp.marginRight
        } else {
            content.height + contentLp.marginTop + contentLp.marginBottom
        }
        val viewSize = if (horizontal) {
            width - lp.paddingLeft - lp.paddingRight
        } else {
            height - lp.paddingTop - lp.paddingBottom
        }
        return max(0f, contentSize - viewSize)
    }

    fun scrollToEnd() {
        if (isLayoutDirty) {
            pendingScrollToEnd = true
            invalidate()
        } else {
            pendingScrollToEnd = false
            setScrollTarget(maxScroll)
        }
    }

    override fun onAttached() {
        super.onAttached()
        updateScrollFrames()
    }

    override fun onDetached() {
        stopScrollFrames()
        super.onDetached()
    }

    private fun updateScrollFrames() {
        if (scrollX == scrollTargetX && scrollY == scrollTargetY) {
            stopScrollFrames()
            return
        }
        if (!isAttached() || scrollFrameCancel != null) return
        scrollFrameCancel = UiFrame.post {
            if (!isAttached()) {
                stopScrollFrames()
                return@post
            }
            val nextX = Chase.approach(scrollX, scrollTargetX)
            val nextY = Chase.approach(scrollY, scrollTargetY)
            if (abs(scrollTargetX - nextX) <= SCROLL_SETTLE_EPSILON_PX &&
                abs(scrollTargetY - nextY) <= SCROLL_SETTLE_EPSILON_PX
            ) {
                scrollTo(scrollTargetX, scrollTargetY)
            } else {
                scrollTo(nextX, nextY)
            }
        }
    }

    private fun stopScrollFrames() {
        scrollFrameCancel?.invoke()
        scrollFrameCancel = null
    }

    override fun renderChildren(context: Canvas) {
        context.pose().pushPose()
        try {
            context.pose().translate(-scrollX, -scrollY)
            super.renderChildren(context)
        } finally {
            context.pose().popPose()
        }
    }

    override fun onMouseScrolled(event: ScrollEvent) {
        if (isMouseOver(event.x, event.y)) {
            event.consume()
            val target = if (orientation == Orientation.HORIZONTAL) scrollTargetX else scrollTargetY
            val delta = if (orientation == Orientation.HORIZONTAL && event.xDelta != 0.0) event.xDelta else event.delta
            setScrollTarget(target - (delta * scrollSpeed).toFloat())
        }
    }

    internal override fun cancelPointer() {
        pointerInside = false
        super.cancelPointer()
    }

    fun setScrollTarget(scrollTarget: Float): ScrollPanelWidget {
        val clamped = Mth.clamp(scrollTarget, 0f, maxScroll)
        if (orientation == Orientation.HORIZONTAL) {
            scrollTargetX = clamped
        } else {
            scrollTargetY = clamped
        }
        updateScrollFrames()
        return this
    }

    fun setScrollSpeed(scrollSpeed: Float): ScrollPanelWidget {
        this.scrollSpeed = scrollSpeed
        return this
    }

    fun getPanelOrientation(): Orientation? = orientation

    fun getPanelScrollSpeed(): Float = scrollSpeed

    override fun scrollTo(x: Float, y: Float) {
        val finalX = Mth.clamp(x, 0f, maxScrollX)
        val finalY = Mth.clamp(y, 0f, maxScrollY)

        val changed = scrollX != finalX || scrollY != finalY
        super.scrollTo(finalX, finalY)
        if (scrollX == scrollTargetX && scrollY == scrollTargetY) stopScrollFrames()
        if (changed) notifyScrollChanged()
    }

    override fun scrollBy(dx: Float, dy: Float) {
        scrollTo(scrollX + dx, scrollY + dy)
    }

    companion object {
        private const val SCROLL_SETTLE_EPSILON_PX = 1e-3f
    }
}

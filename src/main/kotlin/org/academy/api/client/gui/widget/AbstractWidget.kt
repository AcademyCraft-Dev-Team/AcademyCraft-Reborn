package org.academy.api.client.gui.widget

import org.academy.api.client.gui.event.ScrollEvent
import com.mojang.math.Axis
import org.academy.AcademyCraft
import org.academy.internal.client.gui.UiFailures
import org.academy.api.client.gui.animation.Animator
import org.academy.api.client.gui.animation.AnimatorListener
import org.academy.api.client.gui.animation.StateListAnimator
import org.academy.api.client.gui.animation.ValueAnimator
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.Drawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.event.*
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.LocalDrawing
import org.academy.api.client.gui.render.RenderMode
import org.academy.api.client.gui.text.shape.ShapingCache
import org.joml.Matrix3x2d
import org.joml.Vector2d
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

abstract class AbstractWidget : Widget {
    override var layoutParams: WidgetContainer.LayoutParams = WidgetContainer.LayoutParams.NONE
        set(value) {
            field = value
            requestLayout()
            invalidate()
        }

    final override var measuredWidth: Float = 0f
        private set
    final override var measuredHeight: Float = 0f
        private set

    final override var x: Float = 0f
        private set
    final override var y: Float = 0f
        private set

    protected var protectedWidth: Float = 0f

    override var width: Float
        get() = protectedWidth
        set(width) {
            ensureOwnLayoutParams()
            if (layoutParams.width != width || layoutParams.widthMode != SizeMode.FIXED) {
                layoutParams.width = width
                layoutParams.widthMode = SizeMode.FIXED
                requestLayout()
            }
        }

    protected fun ensureOwnLayoutParams() {
        if (layoutParams === WidgetContainer.LayoutParams.NONE) {
            layoutParams = WidgetContainer.LayoutParams()
        }
    }

    protected var protectedHeight: Float = 0f

    override var height: Float
        get() = protectedHeight
        set(value) {
            ensureOwnLayoutParams()
            if (layoutParams.height != value || layoutParams.heightMode != SizeMode.FIXED) {
                layoutParams.height = value
                layoutParams.heightMode = SizeMode.FIXED
                requestLayout()
            }
        }

    override var translationX: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var translationY: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var scaleX: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var scaleY: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var revealX: Float = 1f
        set(value) {
            require(value.isFinite())
            val next = value.coerceIn(0f, 1f)
            if (field == next) return
            field = next
            notifyPlacementChanged()
        }
    override var revealY: Float = 1f
        set(value) {
            require(value.isFinite())
            val next = value.coerceIn(0f, 1f)
            if (field == next) return
            field = next
            notifyPlacementChanged()
        }
    protected val hasRevealClip get() = revealX < 1f || revealY < 1f
    private val revealLeft get() = (width - width * revealX) * originX.coerceIn(0f, 1f)
    private val revealTop get() = (height - height * revealY) * originY.coerceIn(0f, 1f)

    override var rotation: Float = 0.0f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var originX: Float = 0.5f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var originY: Float = 0.5f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var origin: Float
        get() = originX
        set(value) {
            originX = value
            originY = value
        }

    protected fun notifyPlacementChanged() {
        renderGeneration++
        (parent as? AbstractWidgetContainer)?.let {
            it.markPlacementChanged()
            it.onChildPlacementChanged()
        }
    }

    override var visibility: Widget.Visibility = Widget.Visibility.VISIBLE
        set(value) {
            if (field != value) {
                field = value
                if (value != Widget.Visibility.VISIBLE) cancelInput()
                parent?.requestLayout()
                invalidate()
            }
        }

    override var isEnabled: Boolean = true
        set(enabled) {
            field = enabled
            if (!enabled) cancelInput()
            updateStateAnimator()
            invalidate()
        }

    override var isFocused: Boolean = false
        set(focused) {
            if (field != focused && canFocus()) {
                field = focused
                updateStateAnimator()
                invalidate()
                if (focused) onFocusGained() else onFocusLost()
            }
        }
    override var isSelected: Boolean = false
        set(selected) {
            field = selected
            updateStateAnimator()
            invalidate()
        }
    override var isHovered: Boolean = false
        set(hovered) {
            if (field == hovered) return
            field = hovered
            updateStateAnimator()
            if (hoverAffectsDrawing) invalidate()
        }
    protected open val hoverAffectsDrawing get() = true
    override var isClickable: Boolean = false
    override var alpha: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            notifyPlacementChanged()
        }
    override var name: String = ""

    override var stateListAnimator: StateListAnimator? = null
        set(animator) {
            field = animator
            if (isAttached && animator != null) {
                animator.jumpToCurrentState()
                updateStateAnimator()
            }
        }

    override var background: Drawable? = null
        set(value) {
            field = value
            invalidate()
        }
    override var foreground: Drawable? = null
        set(value) {
            field = value
            invalidate()
        }
    override var tooltipText: CharSequence? = null
        set(value) {
            field = value
            invalidate()
        }

    final override var scrollX: Float = 0f
        private set
    final override var scrollY: Float = 0f
        private set

    protected var protectedIsPressed = false
    override val isPressed: Boolean get() = protectedIsPressed
    override var parent: WidgetContainer? = null
        set(value) {
            if (field !== value) {
                rowCacheOwner?.remove(this)
                mountGeneration++
            }
            field = value
        }

    private var isAttached = false
    internal val nodeId = nodeIds.incrementAndGet()
    internal var mountGeneration = 0L
        private set
    internal var renderGeneration = 0L
    private var attachListeners: MutableList<() -> Unit>? = null
    private val attachedAnimators: MutableList<Animator> = ArrayList()
    private val detachListeners: MutableList<() -> Unit> = ArrayList()
    private val postLayoutActions: MutableList<() -> Unit> = ArrayList()
    private var ownRenderCache: LocalDrawing? = null
    private var recordedBackground = 0L
    private var recordedForeground = 0L
    internal var rowCacheOwner: RowCacheBudget? = null

    protected open val canRecordLocally get() = true
    protected open val canReplayDrawing get() = true

    private fun decorationKey(drawable: Drawable?): Long {
        val active = if (drawable is StateListDrawable) drawable.resolve(this) else drawable
        return when (active) {
            null -> 0L
            is ColorDrawable -> 1L + active.color.toUInt().toLong()
            else -> -1L
        }
    }

    internal open fun discardDrawing() {
        ownRenderCache = null
    }

    internal val drawingBytes get() = ownRenderCache?.estimatedBytes ?: 0L

    private var frameUpdateCallback: (() -> Boolean)? = null
    private var frameRegistration = 0L
    private var frameCancel: (() -> Unit)? = null

    fun setFrameUpdate(callback: () -> Boolean) {
        if (frameUpdateCallback === callback) return
        removeFrameUpdate()
        frameUpdateCallback = callback
        registerFrameCallback()
    }

    fun removeFrameUpdate() {
        frameRegistration++
        frameCancel?.invoke()
        frameCancel = null
        frameUpdateCallback = null
    }

    private fun registerFrameCallback() {
        val callback = frameUpdateCallback ?: return
        if (!isAttached || frameCancel != null) return
        val generation = mountGeneration
        val registration = frameRegistration
        frameCancel = UiFrame.post {
            if (generation == mountGeneration && registration == frameRegistration) runFrameUpdate()
        }
    }

    fun runFrameUpdate() {
        val callback = frameUpdateCallback ?: return
        val registration = frameRegistration
        if (!callback() && registration == frameRegistration) removeFrameUpdate()
    }

    override var onLayoutComplete: ((Widget.WidgetLayoutInfo) -> Unit)? = null

    override fun postLayout(action: () -> Unit) {
        postLayoutActions.add(action)
    }

    override var isRenderDirty: Boolean = true
        set(value) {
            field = value
            if (value) {
                renderGeneration++
                parent?.onChildInvalidated(this)
            }
        }

    override var bypassRenderCache: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    protected var isMeasureForced = true
        private set
    private var measureGeneration = ShapingCache.generation
    protected val fontMetricsChanged get() = measureGeneration != ShapingCache.generation
    private var isLayoutRequired = true
    internal var layoutOrder = 0
    private var lastWidthMeasureSpec: MeasureSpec? = null
    private var lastHeightMeasureSpec: MeasureSpec? = null

    private var unconstrainedSize: UnconstrainedSize? = null

    private data class UnconstrainedSize(
        val specWidth: Float,
        val specHeight: Float,
        val width: Float,
        val height: Float
    )

    protected var layoutFrameChanged = true

    protected var needsOnLayout = true

    override fun invalidate() {
        isRenderDirty = true
    }

    override fun render(context: Canvas) {
        if (!isVisible() || revealX == 0f || revealY == 0f) return

        context.pose().pushPose()
        context.alpha().push(alpha)
        try {
            applyTransform(context)
            if (hasRevealClip) {
                val left = revealLeft
                val top = revealTop
                context.clipRect(left, top, left + width * revealX, top + height * revealY)
                try {
                    if (!context.isClippedOut()) renderPlaced(context)
                } finally {
                    context.disableScissor()
                }
            } else {
                renderPlaced(context)
            }
        } finally {
            context.alpha().pop()
            context.pose().popPose()
        }
    }

    protected open fun renderPlaced(context: Canvas) = renderInternal(context)

    internal open fun canReuseDrawing(
        drawing: LocalDrawing,
        backgroundKey: Long = decorationKey(background),
        foregroundKey: Long = decorationKey(foreground)
    ): Boolean = ownRenderCache === drawing && !isRenderDirty && canReplayDrawing && drawing.isValid &&
            recordedBackground == backgroundKey && recordedForeground == foregroundKey

    protected open fun renderInternal(context: Canvas) {
        val backgroundKey = decorationKey(background)
        val foregroundKey = decorationKey(foreground)
        if (AcademyCraft.DEBUG_UI || bypassRenderCache || context.mode == RenderMode.REFERENCE ||
            !canRecordLocally || backgroundKey < 0 || foregroundKey < 0
        ) {
            context.requireRedraw()
            ownRenderCache = null
            context.pose().pushPose()
            try {
                drawLocal(context)
            } finally {
                context.pose().popPose()
            }
            return
        }
        val cache = ownRenderCache
        if (cache != null && canReuseDrawing(cache, backgroundKey, foregroundKey)) {
            context.replay(this, cache)
            return
        }
        UiSampleWindow.count("ownRecordings", 1)
        ownRenderCache = null
        recordedBackground = backgroundKey
        recordedForeground = foregroundKey
        isRenderDirty = false
        val drawing = context.recordLocal(::drawLocal)
        if (drawing.ops.isNotEmpty() || this is WidgetContainer) ownRenderCache = drawing
        context.replay(this, drawing)
    }

    protected open fun drawLocal(context: Canvas) {
        background?.draw(context, this)
        foreground?.draw(context, this)
    }

    protected fun applyTransform(context: Canvas) {
        if (scaleX == 1.0f && scaleY == 1.0f && rotation == 0.0f) return
        val pivotX = width * originX
        val pivotY = height * originY
        context.pose().translate(pivotX, pivotY)
        if (rotation != 0.0f) {
            context.pose().mulPose(Axis.ZP.rotationDegrees(rotation))
        }
        if (scaleX != 1.0f || scaleY != 1.0f) {
            context.pose().scale(scaleX, scaleY)
        }
        context.pose().translate(-pivotX, -pivotY)
    }

    override fun dispatchEvent(event: InputEvent) {
        if (!isAbsoluteEnabled() || visibility != Widget.Visibility.VISIBLE) {
            return
        }

        when (event.type) {
            EventType.MOUSE_PRESSED -> onMousePressed(event as MouseEvent)
            EventType.MOUSE_RELEASED -> onMouseReleased(event as MouseEvent)
            EventType.MOUSE_MOVED -> onMouseMoved(event as MouseEvent)
            EventType.MOUSE_SCROLLED -> onMouseScrolled(event as ScrollEvent)
            EventType.MOUSE_DRAGGED -> onMouseDragged(event as MouseEvent)
            EventType.KEY_PRESSED -> onKeyPressed(event as KeyEvent)
            EventType.KEY_RELEASED -> onKeyReleased(event as KeyEvent)
            EventType.CHAR_TYPED -> onCharTyped(event as CharTypedEvent)
        }
    }

    protected open fun onMousePressed(event: MouseEvent) {
        if (isClickable && isMouseOver(event.x, event.y)) {
            protectedIsPressed = true
            updateStateAnimator()
            invalidate()
            event.consume()
        }
    }

    protected open fun onMouseReleased(event: MouseEvent) {
        if (protectedIsPressed) {
            protectedIsPressed = false
            updateStateAnimator()
            invalidate()
        }
        if (isMouseOver(event.x, event.y)) {
            event.consume()
        }
    }

    protected open fun onMouseMoved(event: MouseEvent) {
    }

    protected open fun onMouseScrolled(event: ScrollEvent) {
    }

    protected open fun onMouseDragged(event: MouseEvent) {
    }

    protected open fun onKeyPressed(event: KeyEvent) {
    }

    protected open fun onKeyReleased(event: KeyEvent) {
    }

    protected open fun onCharTyped(event: CharTypedEvent) {
    }

    override fun measure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        if (visibility == Widget.Visibility.GONE) {
            setMeasuredDimension(0f, 0f)
            lastWidthMeasureSpec = null
            lastHeightMeasureSpec = null
            isMeasureForced = false
            return
        }
        val metricsChanged = fontMetricsChanged
        if (metricsChanged) {
            measureGeneration = ShapingCache.generation
            unconstrainedSize = null
            isMeasureForced = true
            isRenderDirty = true
        }
        val force = isMeasureForced
        val specChanged = widthMeasureSpec != lastWidthMeasureSpec || heightMeasureSpec != lastHeightMeasureSpec
        isMeasureForced = false

        val widthMatches = widthMeasureSpec.mode == MeasureSpec.Mode.EXACTLY && widthMeasureSpec.size == measuredWidth
        val heightMatches =
            heightMeasureSpec.mode == MeasureSpec.Mode.EXACTLY && heightMeasureSpec.size == measuredHeight
        if (!force && (!specChanged || widthMatches && heightMatches)) return

        val unconstrained = widthMeasureSpec.mode == MeasureSpec.Mode.UNSPECIFIED &&
                heightMeasureSpec.mode == MeasureSpec.Mode.UNSPECIFIED && this !is WidgetContainer
        val cached = unconstrainedSize
        if (unconstrained && !force && cached != null &&
            cached.specWidth == widthMeasureSpec.size && cached.specHeight == heightMeasureSpec.size
        ) {
            setMeasuredDimension(cached.width, cached.height)
            lastWidthMeasureSpec = widthMeasureSpec
            lastHeightMeasureSpec = heightMeasureSpec
            return
        }

        val reuseLayout = !specChanged && !metricsChanged && !isLayoutRequired
        isLayoutRequired = true
        lastWidthMeasureSpec = widthMeasureSpec
        lastHeightMeasureSpec = heightMeasureSpec
        UiSampleWindow.count("widgetMeasures", 1)
        performMeasure(widthMeasureSpec, heightMeasureSpec, reuseLayout)
        if (unconstrained && !isMeasureForced) {
            unconstrainedSize =
                UnconstrainedSize(widthMeasureSpec.size, heightMeasureSpec.size, measuredWidth, measuredHeight)
        }
    }

    internal open fun performMeasure(width: MeasureSpec, height: MeasureSpec, reuseLayout: Boolean) {
        onMeasure(width, height)
    }

    internal fun measureFixed(width: Float, height: Float) {
        measure(fixedSpec(lastWidthMeasureSpec, width), fixedSpec(lastHeightMeasureSpec, height))
    }

    private fun fixedSpec(previous: MeasureSpec?, size: Float): MeasureSpec =
        if (previous?.mode == MeasureSpec.Mode.EXACTLY && previous.size.toRawBits() == size.toRawBits()) previous
        else MeasureSpec(MeasureSpec.Mode.EXACTLY, size)

    internal fun remeasureAtFixedSize(): Boolean {
        val width = measuredWidth
        val height = measuredHeight
        measure(checkNotNull(lastWidthMeasureSpec), checkNotNull(lastHeightMeasureSpec))
        return width == measuredWidth && height == measuredHeight
    }

    internal val measuredExactly: Boolean
        get() = lastWidthMeasureSpec?.mode == MeasureSpec.Mode.EXACTLY &&
                lastHeightMeasureSpec?.mode == MeasureSpec.Mode.EXACTLY

    protected open fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        val desiredWidth = layoutParams.paddingLeft + layoutParams.paddingRight
        val desiredHeight = layoutParams.paddingTop + layoutParams.paddingBottom

        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    protected fun setMeasuredDimension(measuredWidth: Float, measuredHeight: Float) {
        this.measuredWidth = measuredWidth
        this.measuredHeight = measuredHeight
    }

    override fun layout(left: Float, top: Float, right: Float, bottom: Float) {
        val newWidth = right - left
        val newHeight = bottom - top
        val changed = left != x || top != y || newWidth != protectedWidth || newHeight != protectedHeight
        val sizeChanged = newWidth != protectedWidth || newHeight != protectedHeight
        x = left
        y = top
        protectedWidth = newWidth
        protectedHeight = newHeight
        layoutFrameChanged = changed
        needsOnLayout = sizeChanged || isLayoutRequired
        isLayoutRequired = false
        if (sizeChanged) {
            invalidate()
        }
        if (layoutFrameChanged) {
            notifyPlacementChanged()
            onLayoutComplete?.invoke(Widget.WidgetLayoutInfo(x, y, protectedWidth, protectedHeight))
            if (postLayoutActions.isNotEmpty()) {
                val actions = ArrayList(postLayoutActions)
                postLayoutActions.clear()
                for (action in actions) action()
            }
        }
    }

    override fun requestLayout() {
        isMeasureForced = true
        unconstrainedSize = null
        invalidate()
        val container = parent
        if (container is AbstractWidgetContainer) container.requestChildLayout(this)
        else container?.requestLayout()
    }

    override fun isVisible(): Boolean {
        return visibility == Widget.Visibility.VISIBLE
    }

    override fun getWidgetState(): Int {
        var state = Widget.NONE
        if (!isEnabled) state = state or Widget.DISABLED
        if (isHovered) state = state or Widget.HOVERED
        if (isPressed) state = state or Widget.PRESSED
        if (isFocused) state = state or Widget.FOCUSED
        if (isSelected) state = state or Widget.SELECTED
        return state
    }

    protected fun updateStateAnimator() {
        stateListAnimator?.setState(getWidgetState())
    }

    override fun scrollTo(x: Float, y: Float) {
        if (scrollX != x || scrollY != y) {
            scrollX = x
            scrollY = y
            notifyPlacementChanged()
        }
    }

    override fun scrollBy(dx: Float, dy: Float) {
        scrollTo(scrollX + dx, scrollY + dy)
    }

    override fun getAbsoluteX(): Float {
        var currentX = x
        var p = parent
        while (p != null) {
            currentX += p.x
            currentX -= p.scrollX
            p = p.parent
        }
        return currentX
    }

    override fun getAbsoluteY(): Float {
        var currentY = y
        var p = parent
        while (p != null) {
            currentY += p.y
            currentY -= p.scrollY
            p = p.parent
        }
        return currentY
    }

    override fun getAbsoluteTranslationX(): Float {
        var currentTX = translationX
        var p = parent
        while (p != null) {
            currentTX += p.translationX
            p = p.parent
        }
        return currentTX
    }

    override fun getAbsoluteTranslationY(): Float {
        var currentTY = translationY
        var p = parent
        while (p != null) {
            currentTY += p.translationY
            p = p.parent
        }
        return currentTY
    }

    override fun getAbsoluteAlpha(): Float {
        var currentAlpha = alpha
        var p = parent
        while (p != null) {
            currentAlpha *= p.alpha
            p = p.parent
        }
        return currentAlpha
    }

    override fun isAbsoluteEnabled(): Boolean {
        var current = this as Widget?
        while (current != null) {
            if (!current.isEnabled) return false
            current = current.parent
        }
        return true
    }

    internal fun cancelInput() {
        (parent as? AbstractWidgetContainer)?.releaseChildInput(this)
        cancelPointer()
        isFocused = false
    }

    internal open fun cancelPointer() {
        if (isHovered) isHovered = false
        if (protectedIsPressed) {
            protectedIsPressed = false
            updateStateAnimator()
            invalidate()
        }
    }

    private fun toLocal(mouseX: Double, mouseY: Double, checkClip: Boolean): Vector2d? {
        val ancestor = parent
        val point = if (ancestor is AbstractWidget) {
            val local = ancestor.toLocal(mouseX, mouseY, checkClip) ?: return null
            if (checkClip && (ancestor.clipChildren || ancestor.hasRevealClip) && !ancestor.containsLocal(local)) return null
            local.add(ancestor.scrollX.toDouble(), ancestor.scrollY.toDouble())
        } else Vector2d(mouseX, mouseY)
        point.sub((x + translationX).toDouble(), (y + translationY).toDouble())
        if (scaleX == 1f && scaleY == 1f && rotation == 0f) return point
        if (scaleX == 0f || scaleY == 0f) return null
        val px = (width * originX).toDouble()
        val py = (height * originY).toDouble()
        val transform = Matrix3x2d().translate(px, py).rotate(Math.toRadians(rotation.toDouble()))
            .scale(scaleX.toDouble(), scaleY.toDouble()).translate(-px, -py)
        transform.invert().transformPosition(point)
        return point.takeIf { it.isFinite }
    }

    protected fun localPointer(mouseX: Double, mouseY: Double): Vector2d? = toLocal(mouseX, mouseY, false)

    private fun containsLocal(point: Vector2d): Boolean {
        if (!hasRevealClip) return point.x >= 0 && point.y >= 0 && point.x < width && point.y < height
        val left = revealLeft
        val top = revealTop
        return point.x >= left && point.y >= top && point.x < left + width * revealX && point.y < top + height * revealY
    }

    override fun isMouseOver(mouseX: Double, mouseY: Double): Boolean =
        toLocal(mouseX, mouseY, true)?.let(::containsLocal) == true

    override fun canFocus(): Boolean {
        return false
    }

    override fun onFocusGained() {
    }

    override fun onFocusLost() {
    }

    override fun isAttached(): Boolean {
        return isAttached
    }

    override fun dispatchAttached() {
        if (isAttached) return
        isAttached = true
        val generation = ++mountGeneration
        onAttached()
        for (listener in attachListeners?.toList().orEmpty()) {
            if (generation != mountGeneration) return
            listener()
        }
        if (generation != mountGeneration) return
        registerFrameCallback()
        if (stateListAnimator != null) {
            stateListAnimator!!.jumpToCurrentState()
            updateStateAnimator()
        }
    }

    override fun dispatchDetached() {
        if (!isAttached) return
        isAttached = false
        rowCacheOwner?.remove(this)
        mountGeneration++
        removeFrameUpdate()
        val listeners = detachListeners.toList()
        detachListeners.clear()
        val failures = UiFailures()
        for (listener in listeners) failures.attempt(listener)
        failures.attempt(::onDetached)
        failures.throwIfAny()
    }

    override fun addOnAttach(action: () -> Unit): () -> Unit {
        val listeners = attachListeners ?: ArrayList<() -> Unit>().also { attachListeners = it }
        listeners.add(action)
        return { listeners.remove(action) }
    }

    override fun addOnDetach(action: () -> Unit) {
        detachListeners.add(action)
    }

    override fun removeOnDetach(action: () -> Unit) {
        detachListeners.remove(action)
    }

    override fun onAttached() {
    }

    override fun onDetached() {
        cancelAnimations()
    }

    override fun startAnimation(animator: Animator) = startAnimation(animator, true)

    override fun startPlacementAnimation(animator: Animator) = startAnimation(animator, false)

    private fun startAnimation(animator: Animator, redrawContent: Boolean) {
        attachedAnimators.add(animator)
        animator.addListener(object : AnimatorListener {
            override fun onAnimationEnd(animation: Animator) {
                attachedAnimators.remove(animation)
            }

            override fun onAnimationCancel(animation: Animator) {
                attachedAnimators.remove(animation)
            }
        })
        if (redrawContent && animator is ValueAnimator) {
            animator.addUpdateListener { invalidate() }
        }
        animator.start()
    }

    override fun cancelAnimations() {
        for (anim in ArrayList(attachedAnimators)) anim.cancel()
        attachedAnimators.clear()
    }

    companion object {
        private val nodeIds = AtomicLong()

        fun resolveSize(desiredSize: Float, spec: MeasureSpec): Float {
            val specMode = spec.mode
            val specSize = spec.size
            return when (specMode) {
                MeasureSpec.Mode.EXACTLY -> specSize
                MeasureSpec.Mode.AT_MOST -> min(desiredSize, specSize)
                else -> desiredSize
            }
        }
    }
}

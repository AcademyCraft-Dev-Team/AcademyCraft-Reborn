package org.academy.api.client.gui.widget

import com.mojang.blaze3d.platform.InputConstants
import kotlin.math.max
import kotlin.math.min
import net.minecraft.util.FastColor.ARGB32
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.KeyEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.text.edit.TextEditCommand
import org.academy.api.client.gui.text.edit.TextEditingState
import org.academy.api.client.gui.text.edit.TextInputKeymap
import org.academy.api.client.gui.text.model.TextBlob
import org.academy.api.client.gui.text.model.TextShapingOptions
import org.academy.api.client.gui.text.record.TextPainter
import org.academy.api.client.gui.text.shape.CaretGeometry
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.gui.text.shape.TextMeasurer
import java.util.function.Consumer
import java.util.function.Predicate

open class TextInputWidget(protected val maxLength: Int) : AbstractWidget(), TextHolder {
    override val canRecordLocally get() = javaClass == TextInputWidget::class.java

    private val editing = TextEditingState(maxLength)
    private val painter = TextPainter()
    private val hintPainter = TextPainter()

    internal override fun discardDrawing() {
        super.discardDrawing()
        painter.clear()
        hintPainter.clear()
    }

    override var textSize: Float = TextShapingOptions.DEFAULT_SIZE
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    override var textColor: Int = 0xFFFFFFFF.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var hintTextColor: Int = 0xFF808080.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var gravity: Int = Gravity.TOP_LEFT
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    override var text: String
        get() = editing.composedText
        set(value) {
            editing.setText(value)
            afterTextChanged()
        }

    var hint: String = ""
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var allowLineBreak: Boolean
        get() = editing.allowLineBreak
        set(value) {
            editing.allowLineBreak = value
        }

    protected var whenEnter: Consumer<String>? = null
    protected var onTextChanged: Consumer<String>? = null
    protected var onFocusLostCallback: Runnable? = null
    protected var clearWhenEnter: Boolean = true

    private var showCaret = true
    private var cancelBlink: (() -> Unit)? = null
    private var lastBlinkTime = 0L
    private var mouseDragging = false
    private var dragStartPos = 0

    init {
        isClickable = true

        editing.onCommittedTextChanged = { committed -> onTextChanged?.accept(committed) }

        val sld = StateListDrawable()
        sld.setDefault(ColorDrawable(0x5F1F1F1F))
        sld.addState(Widget.FOCUSED, ColorDrawable(0x5F5A5A5A))
        background = sld
    }

    override fun onAttached() {
        if (isFocused) startBlink()
    }

    private fun startBlink() {
        if (!isAttached() || cancelBlink != null) return
        cancelBlink = UiFrame.post {
            val now = UiClock.millis()
            if (now - lastBlinkTime >= 500) {
                showCaret = !showCaret
                lastBlinkTime = now
                invalidate()
            }
        }
    }

    override fun drawLocal(context: Canvas) {
        super.drawLocal(context)
        renderText(context)
        if (text.isEmpty() && hint.isNotEmpty() && !isFocused) {
            renderHint(context)
        }
        if (editing.hasSelection) {
            renderSelection(context)
        }
        if (isFocused && showCaret) {
            renderCaret(context)
        }
    }

    private fun renderText(context: Canvas) {
        if (text.isEmpty()) return
        val blob = textLayout()
        val finalScale = 1f
        val (originX, originY) = textOrigin(blob.width, blob.height)
        painter.draw(
            context, text, textSize,
            ARGB32.red(textColor) / 255.0f, ARGB32.green(textColor) / 255.0f, ARGB32.blue(textColor) / 255.0f,
            TextShapingOptions.DEFAULT,
            originX, originY, finalScale,
            context.accumulatedAlpha
        )
    }

    private fun renderHint(context: Canvas) {
        val finalScale = 1f
        val (originX, originY) = textOrigin(
            TextMeasurer.measureWidth(hint, textSize),
            TextMeasurer.measureHeight(hint, textSize)
        )
        hintPainter.draw(
            context, hint, textSize,
            ARGB32.red(hintTextColor) / 255.0f, ARGB32.green(hintTextColor) / 255.0f, ARGB32.blue(hintTextColor) / 255.0f,
            TextShapingOptions.DEFAULT,
            originX, originY, finalScale, context.accumulatedAlpha
        )
    }

    internal fun caretBounds(): Widget.WidgetLayoutInfo {
        val blob = textLayout()
        val finalScale = 1f

        val empty = blob.lines.isEmpty()
        val metrics = if (empty) TextMeasurer.lineMetrics(textSize) else null
        val caretUnit = editing.caretUnit + editing.preeditText.length
        val line = CaretGeometry.lineFor(blob, caretUnit)

        val ascent = line?.ascent ?: metrics?.ascent ?: textSize
        val descent = line?.descent ?: metrics?.descent ?: 0f
        val blockHeight = if (empty) ascent + descent + (metrics?.leading ?: 0f) else blob.height
        val (originX, originY) = textOrigin(blob.width, blockHeight)

        val x = originX + (if (line != null) CaretGeometry.caretX(blob, line, caretUnit) else 0f) * finalScale
        val y = originY + (if (line != null) (line.baselineY - line.ascent) else 0f) * finalScale
        return Widget.WidgetLayoutInfo(x, y, 0.5f, (ascent + descent) * finalScale)
    }

    private fun renderCaret(context: Canvas) {
        val caret = caretBounds()
        context.pose().pushPose()
        context.pose().translate(caret.x, caret.y)
        context.submit(
            FillRectDrawCommand(
                caret.width,
                caret.height,
                1f,
                1f,
                1f,
                context.accumulatedAlpha
            )
        )
        context.pose().popPose()
    }

    private fun renderSelection(context: Canvas) {
        val start = min(editing.selectionStart, editing.selectionEnd)
        val end = max(editing.selectionStart, editing.selectionEnd)
        if (start >= end) return

        val blob = textLayout()
        if (blob.runs.isEmpty()) return

        val startUnit = codeUnitIndex(start)
        val endUnit = codeUnitIndex(end)
        val finalScale = 1f
        val (originX, originY) = textOrigin(blob.width, blob.height)

        for (line in blob.lines) {
            val overlapStart = max(startUnit, line.charStart)
            val overlapEnd = min(endUnit, line.charEnd)
            if (overlapStart >= overlapEnd) continue
            val x0 = CaretGeometry.caretX(blob, line, overlapStart)
            val x1 = CaretGeometry.caretX(blob, line, overlapEnd)
            context.pose().pushPose()
            context.pose().translate(
                originX + x0 * finalScale,
                originY + (line.baselineY - line.ascent) * finalScale
            )
            context.submit(
                FillRectDrawCommand(
                    (x1 - x0).coerceAtLeast(0f),
                    (line.ascent + line.descent) * finalScale,
                    0.3f, 0.5f, 0.8f,
                    context.accumulatedAlpha * 0.5f
                )
            )
            context.pose().popPose()
        }
    }

    override fun onCharTyped(event: CharTypedEvent) {
        if (!isFocused) return
        val hadPreedit = editing.preeditText.isNotEmpty()
        editing.clearPreedit()
        if (!editing.insertCodePoint(event.codePoint)) {
            if (hadPreedit) afterTextChanged()
            return
        }
        afterTextChanged()
        event.consume()
    }

    override fun onKeyPressed(event: KeyEvent) {
        if (!isFocused) return

        val command = TextInputKeymap.resolve(event.keyCode, event.hasControlDownWithQuirk()) ?: return
        val extend = event.hasShiftDown()
        var textChanged = false

        when (command) {
            TextEditCommand.BACKSPACE -> textChanged = editing.backspace()
            TextEditCommand.DELETE -> textChanged = editing.delete()
            TextEditCommand.MOVE_LEFT -> editing.moveLeft(extend)
            TextEditCommand.MOVE_RIGHT -> editing.moveRight(extend)
            TextEditCommand.MOVE_HOME -> editing.moveHome(extend)
            TextEditCommand.MOVE_END -> editing.moveEnd(extend)

            TextEditCommand.NEWLINE -> {
                if (allowLineBreak) {
                    textChanged = editing.insertNewline()
                } else {
                    whenEnter?.accept(text)
                    if (clearWhenEnter) text = ""
                }
            }

            TextEditCommand.SELECT_ALL -> editing.selectAll()

            TextEditCommand.COPY -> {
                if (!editing.hasSelection) return
                copyToClipboard()
            }

            TextEditCommand.CUT -> {
                if (!editing.hasSelection) return
                copyToClipboard()
                editing.deleteSelectedText()
                textChanged = true
            }

            TextEditCommand.PASTE -> textChanged = pasteFromClipboard()
        }

        event.consume()
        if (textChanged) afterTextChanged() else invalidate()
    }

    override fun onMousePressed(event: MouseEvent) {
        if (event.button == InputConstants.MOUSE_BUTTON_LEFT && isMouseOver(event.x, event.y)) {
            mouseDragging = true
            dragStartPos = getCaretPosAtMouse(event.x, event.y)
            editing.beginSelection(dragStartPos)

            showCaret = true
            lastBlinkTime = UiClock.millis()
            event.consume()
            invalidate()
        }
    }

    override fun onMouseReleased(event: MouseEvent) {
        if (event.button == InputConstants.MOUSE_BUTTON_LEFT) {
            mouseDragging = false
            invalidate()
        }
    }

    override fun onMouseDragged(event: MouseEvent) {
        if (mouseDragging && event.button == InputConstants.MOUSE_BUTTON_LEFT) {
            val newCaretPos = getCaretPosAtMouse(event.x, event.y)
            editing.dragSelection(dragStartPos, newCaretPos)
            event.consume()
            invalidate()
        }
    }

    internal override fun cancelPointer() {
        mouseDragging = false
        super.cancelPointer()
    }

    private fun getCaretPosAtMouse(mouseX: Double, mouseY: Double): Int {
        val point = localPointer(mouseX, mouseY) ?: return editing.caretPos
        val blob = textLayout()
        if (blob.lines.isEmpty()) return 0
        val finalScale = 1f
        val (originX, originY) = textOrigin(blob.width, blob.height)

        val textY = (point.y.toFloat() - originY) / finalScale
        var target = blob.lines.first()
        var bestDist = Float.MAX_VALUE
        for (line in blob.lines) {
            val top = line.baselineY - line.ascent
            val bottom = line.baselineY + line.descent
            val dist = when {
                textY < top -> top - textY
                textY > bottom -> textY - bottom
                else -> 0f
            }
            if (dist < bestDist) {
                bestDist = dist
                target = line
            }
        }

        val textX = (point.x.toFloat() - originX) / finalScale
        val unitOffset = CaretGeometry.hitTest(blob, target, textX)
        val composedCp = blob.text.codePointCount(0, unitOffset)
        return mapComposedToCommitted(composedCp)
    }

    private fun mapComposedToCommitted(composedCp: Int): Int {
        val preedit = editing.preeditText
        if (preedit.isEmpty()) return composedCp
        val caret = editing.caretPos
        val preeditLen = preedit.codePointCount(0, preedit.length)
        return when {
            composedCp <= caret -> composedCp
            composedCp >= caret + preeditLen -> composedCp - preeditLen
            else -> caret
        }
    }

    private fun textLayout(): TextBlob = ShapingCache.blob(text, textSize)

    private fun textOrigin(blockWidth: Float, blockHeight: Float): Pair<Float, Float> {
        val lp = layoutParams
        val finalScale = 1f
        val availableWidth = width - lp.paddingLeft - lp.paddingRight
        val availableHeight = height - lp.paddingTop - lp.paddingBottom
        return TextPainter.blockOrigin(
            availableWidth, availableHeight, blockWidth * finalScale, blockHeight * finalScale,
            gravity, lp.paddingLeft, lp.paddingTop
        )
    }

    private fun codeUnitIndex(codePointIndex: Int): Int {
        val committed = editing.committedText
        if (codePointIndex <= 0) return 0
        return committed.offsetByCodePoints(
            0, min(codePointIndex, committed.codePointCount(0, committed.length))
        )
    }

    private fun copyToClipboard() {
        val selectedText = editing.selectedText
        if (selectedText.isNotEmpty()) {
            UiEnvironment.get().setClipboard(selectedText)
        }
    }

    private fun pasteFromClipboard(): Boolean {
        val clipboardText = UiEnvironment.get().clipboard()
        return clipboardText.isNotEmpty() && editing.insertString(clipboardText)
    }

    private fun afterTextChanged() {
        requestLayout()
        invalidate()
    }

    override fun canFocus(): Boolean = true

    override fun onFocusGained() {
        TextInputFocus.acquire(this)
        showCaret = true
        lastBlinkTime = UiClock.millis()
        startBlink()
    }

    override fun onFocusLost() {
        cancelBlink?.invoke()
        cancelBlink = null
        mouseDragging = false
        editing.clearPreedit()
        TextInputFocus.release(this)
        showCaret = false
        onFocusLostCallback?.run()
        afterTextChanged()
    }

    override fun onDetached() {
        super.onDetached()
        if (isFocused) isFocused = false
    }

    fun setWhenEnter(callback: Consumer<String>?): TextInputWidget {
        whenEnter = callback
        return this
    }

    fun setOnTextChanged(callback: Consumer<String>?): TextInputWidget {
        onTextChanged = callback
        return this
    }

    fun setOnFocusLost(callback: Runnable?): TextInputWidget {
        onFocusLostCallback = callback
        return this
    }

    fun setClearWhenEnter(clear: Boolean): TextInputWidget {
        clearWhenEnter = clear
        return this
    }

    fun setInputValidator(validator: Predicate<String>?): TextInputWidget {
        editing.inputValidator = validator
        return this
    }

    fun setAllowLineBreak(allowLineBreak: Boolean): TextInputWidget {
        this.allowLineBreak = allowLineBreak
        return this
    }

    fun getTextMaxLength(): Int = maxLength

    internal fun updatePreedit(event: String?): Boolean {
        if (!isFocused) return false
        editing.updatePreedit(event)
        afterTextChanged()
        return true
    }
}

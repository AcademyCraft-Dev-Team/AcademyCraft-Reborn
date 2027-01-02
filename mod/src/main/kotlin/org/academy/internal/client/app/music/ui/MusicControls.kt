package org.academy.internal.client.app.music.ui

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.image
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.InputEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.util.ClientUtil

internal class MusicControls(private val playClick: () -> Unit = ClientUtil::playDownSound) {
    private var owner: MusicButton? = null
    private var pressed: MusicButton? = null
    private val shadow: TextWidget
    private val caption: TextWidget
    private val hint = FrameLayoutWidget().apply {
        lp { sizeMode(SizeMode.WRAP_CONTENT) }

        isEnabled = false
        visibility = Widget.Visibility.INVISIBLE

        shadow = text("", "shadow") {
            lp { sizeMode(SizeMode.WRAP_CONTENT) }

            textSize = 7f
            textColor = 0xFF000000.toInt()
            alpha = 0.55f
            translationX = 0.5f
            translationY = 0.5f
        }

        caption = text("", "caption") {
            lp { sizeMode(SizeMode.WRAP_CONTENT) }

            textSize = shadow.textSize
        }
    }

    fun install(root: FrameLayoutWidget) {
        root.add("music_hint", hint)
    }

    fun cancel() {
        pressed?.disarm()
        pressed = null
        owner = null
        hint.visibility = Widget.Visibility.INVISIBLE
    }

    private fun show(button: MusicButton) {
        val label = button.tooltipText?.toString() ?: return
        val root = hint.parent ?: return
        owner = button
        shadow.text = label
        caption.text = label
        val width = TextWidget.getTextWidth(label, caption.textSize)
        val x = button.getAbsoluteX() - root.getAbsoluteX()
        val y = button.getAbsoluteY() - root.getAbsoluteY()
        val below = y < 22f || (x > 130f && y > 130f && y + button.height + 13f <= root.height)
        hint.translationX = (x + (button.width - width) / 2f)
            .coerceIn(3f, (root.width - width - 3f).coerceAtLeast(3f))
        hint.translationY = if (below) y + button.height + 3f else y - 14f
        hint.visibility = Widget.Visibility.VISIBLE
        hint.invalidate()
    }

    fun button(label: String? = null, action: () -> Unit): ButtonWidget =
        MusicButton(action).apply { tooltipText = label }

    fun icon(texture: ResourceLocation, label: String, width: Float = 22f, action: () -> Unit) =
        MusicButton(action).apply {
            lp { size(width, 20f) }

            tooltipText = label
            background = null

            glyph = image(texture, "icon") {
                lp {
                    size(12f, 12f)
                    gravity(Gravity.CENTER)
                }

                alpha = 0.86f
            }
        }

    inner class MusicButton(private val action: () -> Unit) : ButtonWidget() {
        var glyph: ImageWidget? = null
        private var downY = 0f

        init {
            background = StateListDrawable().apply {
                addState(Widget.PRESSED, ColorDrawable(0x16000000))
                addState(Widget.HOVERED, ColorDrawable(0x0CFFFFFF))
                setDefault(ColorDrawable(0))
            }
        }

        override var isHovered: Boolean
            get() = super.isHovered
            set(value) {
                if (value == super.isHovered) return
                super.isHovered = value
                if (value) show(this) else {
                    if (owner === this) {
                        owner = null
                        hint.visibility = Widget.Visibility.INVISIBLE
                    }
                    if (pressed === this) disarm()
                }
                animateGlyph()
            }

        fun changeIcon(texture: ResourceLocation, label: String) {
            if (tooltipText == label) return
            glyph?.setTexture(texture)
            tooltipText = label
            if (isHovered) show(this)
            glyph?.scaleX = 0.72f
            glyph?.scaleY = 0.72f
            animateGlyph()
        }

        private fun animateGlyph() {
            val icon = glyph ?: return
            val target = if (isPointerDown) 0.82f else if (isHovered) 1.16f else 1f
            icon.cancelAnimations()
            icon.alpha = if (isHovered) 1f else 0.86f
            icon.startAnimation(
                ObjectAnimator.ofFloat({ icon.scaleX }, { scale ->
                    icon.scaleX = scale
                    icon.scaleY = scale
                }, target).setDuration(if (isPointerDown) 60L else 125L)
                    .setInterpolator(EasingFunctions.EASE_OUT_CUBIC)
            )
        }

        override fun onInterceptEvent(event: InputEvent): Boolean =
            event.type == EventType.MOUSE_PRESSED || event.type == EventType.MOUSE_RELEASED

        override fun onMousePressed(event: MouseEvent) {
            if (event.button != InputConstants.MOUSE_BUTTON_LEFT || !isMouseOver(event.x, event.y)) return
            pressed?.disarm()
            pressed = this
            downY = getAbsoluteY()
            isPointerDown = true
            animateGlyph()
            invalidate()
            event.consume()
        }

        fun disarm() {
            pressed = null
            isPointerDown = false
            animateGlyph()
            invalidate()
        }

        override fun onMouseReleased(event: MouseEvent) {
            if (event.button != InputConstants.MOUSE_BUTTON_LEFT || pressed !== this) return
            disarm()
            event.consume()
            if (downY != getAbsoluteY() || !isMouseOver(event.x, event.y)) return
            playClick()
            action()
        }

        override fun onDetached() {
            if (owner === this || pressed === this) cancel()
            super.onDetached()
        }
    }
}

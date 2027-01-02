package org.academy.api.client.gui.screen

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.inventory.SlotWidget
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.AbstractContainerMenu
import org.academy.AcademyCraft
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.drawable.TextureDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R

internal fun LinearLayoutWidget.revealInventory(page: FrameLayoutWidget, duration: Long) {
    originY = 0f
    page.originY = 0f
    startPlacementAnimation(
        ObjectAnimator.ofFloat({ progress ->
            alpha = progress
            revealY = progress
            page.scaleY = progress
        }, 0f, 1f)
            .setDuration(duration)
            .setInterpolator(EasingFunctions.EASE_OUT_EXPO)
    )
}

abstract class ContainerUiScreen<T : AbstractContainerMenu> protected constructor(
    menu: T,
    playerInventory: Inventory,
    title: Component
) : AbstractContainerScreen<T>(menu, playerInventory, title), ScreenUiHost {
    final override val screenUi = ScreenUi(standaloneFrame())

    private val gestures = InventoryGestures()
    private val inventory get() = InventoryGeometry(invHeight(), invTranslationY())
    private val canUseSlots get() = isHandleContainer && isRenderInventory && inventory.visible

    protected open val infoPanelWidth: Int = 0
    var isHandleContainer: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            cancelInventoryGestures()
        }

    private val handleContainer: Boolean
        get() = isHandleContainer && !TextInputFocus.isActiveWithin(root)
    var isRenderInventory: Boolean = true
        set(renderInventory) {
            if (field != renderInventory) cancelInventoryGestures()
            field = renderInventory
            invVisible.invoke(renderInventory)
        }
    private var invHeight: () -> Float = { 1f }
    private var invTranslationY: () -> Float = { 1f }
    private var invVisible = { _: Boolean -> }

    override fun cancelScreenPointer() = cancelInventoryGestures()

    private fun cancelInventoryGestures() {
        gestures.cancel()
        setQuickCrafting(false)
        quickCraftSlots.clear()
        root.cancelPointer()
    }

    override fun init() {
        cancelInventoryGestures()
        super.init()
        if (infoPanelWidth > 0 && leftPos + imageWidth + infoPanelWidth > width) {
            leftPos = maxOf(16, width - imageWidth - infoPanelWidth)
            updateSlotWidgets()
        }

        screenUi.rebuild {
            val finalHeight = 187f
            val duration = 600L

            row("main") {
                lp(height = finalHeight) {
                    widthMode(SizeMode.WRAP_CONTENT)
                    margin((leftPos - 16).toFloat(), (topPos - 22).toFloat(), 0f, 0f)
                }

                val buttonInv: RadioButtonWidget
                val buttonGroupPage = radioGroup("button_group_page") {
                    lp(width = 16f)
                    orientation = Orientation.VERTICAL

                    buttonInv = add("inv", createButtonPage(R.textures.gui.icon.icon_inv)) {
                        lp(height = 16f)
                    }
                    selectButton(buttonInv)
                }

                val pageInv: FrameLayoutWidget
                val content = frame("content") {
                    lp(imageWidth.toFloat(), finalHeight)

                    pageInv = frame("page_inv") {
                        invTranslationY = { translationY }
                        invHeight = { height * scaleY }
                        invVisible = {
                            visibility = if (it) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
                        }

                        blendQuad("back") { alpha = 0.5f }
                        image(R.textures.gui.element.ui_inventory, "inv")
                    }
                }

                revealInventory(pageInv, duration)
                onInit(buttonGroupPage, buttonInv, content, pageInv)
            }
        }
    }

    protected abstract fun onInit(
        buttonGroupPage: RadioGroupWidget,
        buttonInv: RadioButtonWidget,
        content: FrameLayoutWidget,
        pageInv: FrameLayoutWidget
    )

    protected fun createButtonPage(textureLocation: Identifier): RadioButtonWidget {
        return RadioButtonWidget().apply {
            background = StateListDrawable().apply {
                setDefault(TextureDrawable(textureLocation).apply {
                    tintColor = 0xFFE6E6E6.toInt()
                })

                val hoveredDrawable = TextureDrawable(textureLocation).apply {
                    tintColor = -0x1
                }

                addState(Widget.FOCUSED, hoveredDrawable)
                addState(Widget.SELECTED, hoveredDrawable)
                addState(Widget.HOVERED, hoveredDrawable)
                addState(Widget.PRESSED, hoveredDrawable)
            }
        }
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor) {
        if (!extractUiLayer(graphics)) return

        val geometry = inventory
        if (isRenderInventory && geometry.visible) {
            val pose = graphics.pose()
            pose.pushMatrix()
            try {
                pose.translate(0f, topPos + geometry.top)
                pose.scale(1f, geometry.scale)
                pose.translate(0f, 22f - topPos)
                extractContents(graphics)
            } finally {
                pose.popMatrix()
            }
            extractCarriedItem(graphics)
        }
    }

    override fun isHovering(left: Int, top: Int, w: Int, h: Int, xm: Double, ym: Double): Boolean {
        if (!canUseSlots) return false
        val local = inventory.unproject(ym - topPos) ?: return false
        return super.isHovering(left, top, w, h, xm, local + topPos)
    }

    override fun removed() {
        cancelInventoryGestures()
        try {
            super.removed()
        } finally {
            screenUi.detach()
        }
    }

    override fun updateSlotWidgets() {
        val tooltip = SlotWidget.defaultTooltip(minecraft)
        setSlotWidgets(menu.slots.map { slot ->
            object : SlotWidget(slot, minecraft, imageWidth, leftPos, topPos, tooltip) {
                override fun areCoordinatesInRectangle(mouseX: Double, mouseY: Double): Boolean {
                    if (!canUseSlots) return false
                    val local = inventory.unproject(mouseY - topPos) ?: return false
                    return super.areCoordinatesInRectangle(mouseX, local + topPos)
                }

                override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor) {
                    val pose = graphics.pose()
                    pose.pushMatrix()
                    pose.scaleAround(2f / 3f, x + 9f, y + 9f)
                    super.extractWidgetRenderState(graphics)
                    pose.popMatrix()
                }
            }
        })
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        extractBlurredBackground(graphics)
        extractTransparentBackground(graphics)
        minecraft.gui.hud.extractDeferredSubtitles()
    }

    override fun extractLabels(graphics: GuiGraphicsExtractor) {
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        if (!screenUi.mouseMoved(mouseX, mouseY)) super.mouseMoved(mouseX, mouseY)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        screenUi.mouseScrolled(mouseX, mouseY, scrollY) ||
                canUseSlots && super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun mouseReleased(e: MouseButtonEvent): Boolean = routePointer(e, true, 0.0, 0.0)

    override fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean =
        routePointer(e, false, mouseX, mouseY)

    private fun routePointer(e: MouseButtonEvent, release: Boolean, dx: Double, dy: Double): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) {
            cancelInventoryGestures()
            return true
        }
        return when (gestures.owner(e.button(), release)) {
            InventoryGestures.Owner.WIDGET -> {
                val event = if (release) MouseEvent.createReleaseEvent(e.x(), e.y(), e.button())
                else MouseEvent.createDragEvent(e.x(), e.y(), e.button(), dx, dy)
                root.dispatchEvent(event)
                true
            }

            InventoryGestures.Owner.MENU -> {
                if (!canUseSlots) cancelInventoryGestures()
                else if (release) super.mouseReleased(e) else super.mouseDragged(e, dx, dy)
                true
            }

            null -> false
        }
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) {
            cancelInventoryGestures()
            return true
        }
        return gestures.press(e.button(), canUseSlots, {
            val event = MouseEvent.createPressEvent(e.x(), e.y(), e.button())
            root.dispatchEvent(event)
            event.isConsumed
        }, { super.mouseClicked(e, isDoubleClick) })
    }

    override fun keyPressed(e: KeyEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureKeyboard()) return true

        if (e.key() == InputConstants.KEY_F12) {
            AcademyCraft.DEBUG_UI = !AcademyCraft.DEBUG_UI
            return true
        }

        if (screenUi.keyPressed(e)) return true
        if (e.key() == InputConstants.KEY_ESCAPE && shouldCloseOnEsc()) {
            onClose()
            return true
        }
        return handleContainer && super.keyPressed(e)
    }

    override fun keyReleased(e: KeyEvent): Boolean =
        screenUi.keyReleased(e) || handleContainer && super.keyReleased(e)

    override fun charTyped(e: CharacterEvent): Boolean =
        screenUi.charTyped(e) || handleContainer && super.charTyped(e)

    override fun hasClickedOutside(mouseX: Double, mouseY: Double): Boolean {
        if (!canUseSlots) return false
        return !inventory.contains(mouseX - leftPos, mouseY - topPos, imageWidth + infoPanelWidth) &&
                root.children.values.none { it.isVisible() && it.isMouseOver(mouseX, mouseY) }
    }
}

package org.academy.api.client.gui.screen

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import org.academy.AcademyCraft
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.drawable.TextureDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.MouseButtonEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.input.CharacterEvent
import org.academy.api.client.input.KeyEvent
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
    private val screenInput = ScreenInput()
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
        isQuickCrafting = false
        quickCraftSlots.clear()
        hoveredSlot = null
        root.cancelPointer()
    }

    override fun init() {
        cancelInventoryGestures()
        super.init()
        if (infoPanelWidth > 0 && leftPos + imageWidth + infoPanelWidth > width) {
            leftPos = maxOf(16, width - imageWidth - infoPanelWidth)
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

    protected fun createButtonPage(textureLocation: ResourceLocation): RadioButtonWidget {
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

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, a: Float) {
        if (isRenderInventory && inventory.visible) {
            super.render(graphics, mouseX, mouseY, a)
            renderTooltip(graphics, mouseX, mouseY)
        } else {
            hoveredSlot = null
            renderBackground(graphics, mouseX, mouseY, a)
        }
    }

    override fun renderBg(graphics: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        extractUiLayer(graphics)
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

    override fun renderSlotContents(
        graphics: GuiGraphics,
        itemstack: ItemStack,
        slot: Slot,
        itemCount: String?
    ) {
        val pose = graphics.pose()
        pose.pushPose()
        try {
            val geometry = inventory
            pose.translate(0f, geometry.top, 0f)
            pose.scale(1f, geometry.scale, 1f)
            pose.translate(0f, 22f, 0f)
            super.renderSlotContents(graphics, itemstack, slot, itemCount)
        } finally {
            pose.popPose()
        }
    }

    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, a: Float) {
        renderBlurredBackground(a)
        super.renderBackground(graphics, mouseX, mouseY, a)
    }

    override fun renderLabels(graphics: GuiGraphics, xm: Int, ym: Int) {
    }

    override fun mouseClicked(x: Double, y: Double, button: Int): Boolean {
        val event = MouseButtonEvent(x, y, button)
        return mouseClicked(event, screenInput.isDoubleClick(event))
    }

    override fun mouseReleased(x: Double, y: Double, button: Int): Boolean =
        mouseReleased(MouseButtonEvent(x, y, button))

    override fun mouseDragged(x: Double, y: Double, button: Int, dx: Double, dy: Double): Boolean =
        mouseDragged(MouseButtonEvent(x, y, button), dx, dy)

    override fun keyPressed(key: Int, scanCode: Int, modifiers: Int): Boolean =
        keyPressed(KeyEvent(key, scanCode, modifiers))

    override fun keyReleased(key: Int, scanCode: Int, modifiers: Int): Boolean =
        keyReleased(KeyEvent(key, scanCode, modifiers))

    override fun charTyped(char: Char, modifiers: Int): Boolean =
        screenInput.charTyped(char, modifiers, ::charTyped)

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        if (!screenUi.mouseMoved(mouseX, mouseY)) super.mouseMoved(mouseX, mouseY)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        screenUi.mouseScrolled(mouseX, mouseY, scrollY) ||
                canUseSlots && super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    open fun mouseReleased(e: MouseButtonEvent): Boolean = routePointer(e, true, 0.0, 0.0)

    open fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean =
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
                else if (release) super.mouseReleased(e.x(), e.y(), e.button()) else super.mouseDragged(e.x(), e.y(), e.button(), dx, dy)
                true
            }

            null -> false
        }
    }

    open fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) {
            cancelInventoryGestures()
            return true
        }
        return gestures.press(e.button(), canUseSlots, {
            val event = MouseEvent.createPressEvent(e.x(), e.y(), e.button())
            root.dispatchEvent(event)
            event.isConsumed
        }, { super.mouseClicked(e.x(), e.y(), e.button()) })
    }

    open fun keyPressed(e: KeyEvent): Boolean {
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
        return handleContainer && super.keyPressed(e.key(), e.scancode(), e.modifiers())
    }

    open fun keyReleased(e: KeyEvent): Boolean =
        screenUi.keyReleased(e) || handleContainer && super.keyReleased(e.key(), e.scancode(), e.modifiers())

    open fun charTyped(e: CharacterEvent): Boolean =
        screenUi.charTyped(e) || handleContainer && dispatchVanillaCharacter(e)

    private fun dispatchVanillaCharacter(e: CharacterEvent): Boolean {
        var consumed = false
        for (char in Character.toChars(e.codepoint())) {
            consumed = super.charTyped(char, e.modifiers()) || consumed
        }
        return consumed
    }

    override fun hasClickedOutside(mouseX: Double, mouseY: Double, guiLeft: Int, guiTop: Int, button: Int): Boolean {
        if (!canUseSlots) return false
        return !inventory.contains(mouseX - guiLeft, mouseY - guiTop, imageWidth + infoPanelWidth) &&
                root.children.values.none { it.isVisible() && it.isMouseOver(mouseX, mouseY) }
    }
}

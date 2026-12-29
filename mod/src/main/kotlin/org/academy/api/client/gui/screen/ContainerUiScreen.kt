package org.academy.api.client.gui.screen

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import org.academy.api.client.input.CharacterEvent
import org.academy.api.client.input.KeyEvent
import org.academy.api.client.gui.event.MouseButtonEvent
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
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.api.client.gui.event.KeyEvent as GuiKeyEvent

abstract class ContainerUiScreen<T : AbstractContainerMenu> protected constructor(
    menu: T,
    playerInventory: Inventory,
    title: Component
) : AbstractContainerScreen<T>(menu, playerInventory, title), RenderRoot {
    private val screenInput = ScreenInput()
    override val root = standaloneFrame {
        name = "root"
    }

    protected open val infoPanelWidth: Int = 0
    var isHandleContainer: Boolean = true

    private val handleContainer: Boolean
        get() = isHandleContainer && !TextInputFocus.isActiveWithin(root)
    var isRenderInventory: Boolean = true
        set(renderInventory) {
            field = renderInventory
            invVisible.invoke(renderInventory)
        }
    private var invHeight: () -> Float = { 1f }
    private var invTranslationY: () -> Float = { 1f }
    private var invVisible = { _: Boolean -> }

    override fun init() {
        super.init()
        if (infoPanelWidth > 0 && leftPos + imageWidth + infoPanelWidth > width) {
            leftPos = maxOf(16, width - imageWidth - infoPanelWidth)
        }
        ImGuiUtilApi.clearEventsQueue()

        root.apply {
            clearChildren()

            val finalHeight = 187f
            val duration = 600L

            lateinit var buttonGroupPage: RadioGroupWidget
            lateinit var buttonInv: RadioButtonWidget
            lateinit var content: FrameLayoutWidget
            lateinit var pageInv: FrameLayoutWidget

            row("main") {
                lp {
                    widthMode(SizeMode.WRAP_CONTENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                    margin((leftPos - 16).toFloat(), (topPos - 22).toFloat(), 0f, 0f)
                }

                startAnimation(
                    ObjectAnimator.ofFloat({ alpha = it }, 0f, 1.0f)
                        .setDuration(duration)
                        .setInterpolator(EasingFunctions.EASE_OUT_EXPO)
                )

                startAnimation(
                    ObjectAnimator.ofFloat({ height = it }, 0f, finalHeight)
                        .setDuration(duration)
                        .setInterpolator(EasingFunctions.EASE_OUT_EXPO)
                )

                buttonGroupPage = radioGroup("button_group_page") {
                    lp {
                        width(16f)
                        heightMode(SizeMode.WRAP_CONTENT)
                    }

                    orientation = Orientation.VERTICAL

                    buttonInv = add(
                        "inv", createButtonPage(
                            R.textures.gui.icon.icon_inv
                        ).apply {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                height(16f)
                            }
                            selectButton(this)
                        }
                    )
                }

                content = frame("content") {
                    lp {
                        width(imageWidth.toFloat())
                        height(187f)
                    }

                    pageInv = frame("page_inv") {
                        lp {
                            matchParent()
                        }

                        invTranslationY = { translationY }
                        invHeight = { height }
                        invVisible = {
                            visibility = (if (it) Widget.Visibility.VISIBLE else Widget.Visibility.GONE)
                        }
                        startAnimation(
                            ObjectAnimator.ofFloat({
                                height = it

                            }, 0f, finalHeight).setDuration(duration)
                                .setInterpolator(EasingFunctions.EASE_OUT_EXPO)
                        )

                        blendQuad("back") {
                            lp {
                                matchParent()
                            }

                            alpha = 0.5f
                        }

                        image(R.textures.gui.element.ui_inventory, "inv") {
                            lp {
                                matchParent()
                            }
                        }
                    }
                }
            }

            onInit(buttonGroupPage, buttonInv, content, pageInv)

            if (!isAttached()) dispatchAttached()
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
        if (isRenderInventory) {
            super.render(graphics, mouseX, mouseY, a)
            renderTooltip(graphics, mouseX, mouseY)
        } else {
            renderBackground(graphics, mouseX, mouseY, a)
        }
    }

    override fun renderBg(graphics: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        ScreenDispatcher.draw(graphics)
    }

    override fun removed() {
        super.removed()
        root.apply {
            if (isAttached()) dispatchDetached()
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
        pose.translate(0f, invTranslationY(), 0f)
        pose.scale(1f, invHeight() / 187f, 1f)
        pose.translate(slot.x + 8f, slot.y + 8f, 0f)
        pose.scale(2 / 3f, 2 / 3f, 1f)
        pose.translate(-slot.x - 8f, -slot.y - 8f, 0f)

        super.renderSlotContents(graphics, itemstack, slot, itemCount)

        pose.popPose()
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

    open fun keyReleased(event: KeyEvent): Boolean =
        super.keyReleased(event.key(), event.scancode(), event.modifiers())

    override fun charTyped(char: Char, modifiers: Int): Boolean =
        screenInput.charTyped(char, modifiers, ::charTyped)

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        if (ImGuiUtilApi.wantCaptureMouse()) return

        val event: MouseEvent = MouseEvent.createMoveEvent(mouseX, mouseY)
        root.dispatchEvent(event)
        super.mouseMoved(mouseX, mouseY)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event = MouseEvent.createScrollEvent(mouseX, mouseY, scrollY)
        root.dispatchEvent(event)
        val rootResult = event.isConsumed

        var superResult = false
        if (isHandleContainer) superResult = super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

        return rootResult || superResult
    }

    open fun mouseReleased(e: MouseButtonEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event: MouseEvent = MouseEvent.createReleaseEvent(e.x(), e.y(), e.button())
        root.dispatchEvent(event)
        val rootResult = event.isConsumed

        var superResult = false
        if (isHandleContainer) superResult = super.mouseReleased(e.x(), e.y(), e.button())

        return rootResult || superResult
    }

    open fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event: MouseEvent = MouseEvent.createDragEvent(
            e.x(), e.y(), e.button(), mouseX, mouseY
        )
        root.dispatchEvent(event)
        val rootResult = event.isConsumed

        var superResult = false
        if (isHandleContainer) superResult = super.mouseDragged(e.x(), e.y(), e.button(), mouseX, mouseY)

        return rootResult || superResult
    }

    open fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event: MouseEvent = MouseEvent.createPressEvent(e.x(), e.y(), e.button())
        root.dispatchEvent(event)
        val rootResult = event.isConsumed

        var superResult = false
        if (isHandleContainer) superResult = super.mouseClicked(e.x(), e.y(), e.button())

        return rootResult || superResult
    }

    open fun keyPressed(e: KeyEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureKeyboard()) return true

        if (e.key() == InputConstants.KEY_F12) {
            AcademyCraft.DEBUG_UI = !AcademyCraft.DEBUG_UI
            return true
        }

        val event = GuiKeyEvent(
            EventType.KEY_PRESSED, e.key(), e.keycode(), e.modifiers()
        )
        root.dispatchEvent(event)
        if (event.isConsumed) return true
        if (e.key() == InputConstants.KEY_ESCAPE && shouldCloseOnEsc()) {
            onClose()
            return true
        }
        return handleContainer && super.keyPressed(e.key(), e.scancode(), e.modifiers())
    }

    open fun charTyped(e: CharacterEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureKeyboard()) return true

        val event = CharTypedEvent(e.codepoint())
        root.dispatchEvent(event)
        if (event.isConsumed) return true
        return handleContainer && dispatchVanillaCharacter(e)
    }

    private fun dispatchVanillaCharacter(e: CharacterEvent): Boolean {
        var consumed = false
        for (char in Character.toChars(e.codepoint())) {
            consumed = super.charTyped(char, e.modifiers()) || consumed
        }
        return consumed
    }

    override fun hasClickedOutside(mouseX: Double, mouseY: Double, guiLeft: Int, guiTop: Int, button: Int): Boolean {
        return mouseX < guiLeft || mouseY < guiTop - 22 || mouseX >= guiLeft + imageWidth + infoPanelWidth || mouseY >= guiTop + 187
    }
}

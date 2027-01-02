package org.academy.internal.client.gui.screen

import net.minecraft.core.BlockPos
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.RadioButtonWidget
import org.academy.api.client.gui.widget.RadioGroupWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.util.AnimationUtil

internal class DeviceAssetPage(
    val ui: DeviceAssetUi,
    val page: FrameLayoutWidget,
    val button: RadioButtonWidget,
    private val pageButtons: RadioGroupWidget,
    private val invButton: RadioButtonWidget
) {
    private var lastOwner: Boolean? = null

    fun hide() {
        AnimationUtil.hide(page)
    }

    fun show() {
        ui.refresh(force = true)
        AnimationUtil.show(page)
    }

    fun tick(owner: Boolean) {
        if (lastOwner != owner) {
            lastOwner = owner
            if (!owner && page.visibility == Widget.Visibility.VISIBLE) {
                pageButtons.selectButton(invButton)
            }
        }
        if (owner && page.visibility == Widget.Visibility.VISIBLE) {
            ui.refresh()
        }
    }

    companion object {
        fun attach(
            pageButtons: RadioGroupWidget,
            invButton: RadioButtonWidget,
            content: FrameLayoutWidget,
            devicePos: BlockPos,
            isOwner: () -> Boolean,
            createRailButton: () -> RadioButtonWidget
        ): DeviceAssetPage {
            val ui = DeviceAssetUi(devicePos, isOwner) { pageButtons.selectButton(invButton) }
            val page = ui.build()
            page.visibility = Widget.Visibility.GONE
            page.isEnabled = false
            content.add("page_asset", page)

            val button = createRailButton()
            MisakaMachineUi.sizeRailButton(button)

            button.visibility = Widget.Visibility.VISIBLE
            button.isEnabled = true
            pageButtons.add("asset", button)

            val attached = DeviceAssetPage(ui, page, button, pageButtons, invButton)
            attached.tick(isOwner())
            return attached
        }
    }
}

package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.ProgressBarWidget
import org.academy.api.client.gui.widget.RadioButtonWidget
import org.academy.api.client.gui.widget.RadioGroupWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.internal.common.world.inventory.MisakaDiningTableMenu
import org.academy.internal.common.world.item.Items

class MisakaDiningTableScreen(
    menu: MisakaDiningTableMenu,
    playerInventory: Inventory,
    title: Component
) : ContainerUiScreen<MisakaDiningTableMenu>(menu, playerInventory, title) {
    private val capacity = Items.MISAKA_TOWER.get().defaultInstance.maxStackSize * MisakaDiningTableMenu.FOOD_SLOTS
    private lateinit var stock: TextWidget
    private lateinit var meter: ProgressBarWidget
    private var lastCount = -1

    override fun onInit(
        pageButtons: RadioGroupWidget,
        invButton: RadioButtonWidget,
        content: FrameLayoutWidget,
        invPage: FrameLayoutWidget
    ) {
        invPage.addChild("title", label(title.string, 8f, 8f, 104f, 8f))
        invPage.addChild("range", label(
            Component.translatable("gui.academy.misaka_dining_table.range").string,
            114f, 8f, 54f, 6f, Gravity.CENTER_RIGHT
        ).apply { alpha = 0.8f })
        invPage.addChild("rule", FillWidget(0x99FFFFFF.toInt()).apply {
            layoutParams = at(8f, 24f, 160f, 1f)
        })
        invPage.addChild("meal", label(Component.translatable("item.academy.misaka_tower").string, 8f, 30f, 86f, 7f))
        stock = label("", 94f, 30f, 74f, 7f, Gravity.CENTER_RIGHT)
        invPage.addChild("stock", stock)
        for (index in 0 until MisakaDiningTableMenu.FOOD_SLOTS) {
            val slot = menu.getSlot(index)
            // ContainerUiScreen positions the page 22 px above the vanilla slot origin.
            val top = slot.y + 22f
            invPage.addChild("rim_$index", FillWidget(0xBCFFFFFF.toInt()).apply {
                layoutParams = at(slot.x - 1f, top - 1f, 18f, 18f)
            })
            invPage.addChild("well_$index", FillWidget(0xDA000000.toInt()).apply {
                layoutParams = at(slot.x.toFloat(), top, 16f, 16f)
            })
        }
        meter = ProgressBarWidget().apply {
            layoutParams = at(8f, 71f, 160f, 1.5f)
            setMax(capacity.toFloat())
            setBarColors(0x44FFFFFF, 0xFF25C4FF.toInt())
        }
        invPage.addChild("capacity", meter)
        invPage.addChild("inventory", label(
            Component.translatable("container.inventory").string, 8f, 88f, 82f, 7f
        ).apply { alpha = 0.75f })
        lastCount = -1
        refreshStock()
    }

    override fun containerTick() {
        super.containerTick()
        refreshStock()
    }

    private fun refreshStock() {
        val count = (0 until MisakaDiningTableMenu.FOOD_SLOTS).sumOf { menu.getSlot(it).item.count }
        if (count == lastCount) return
        lastCount = count
        stock.text = if (count == 0) Component.translatable("gui.academy.misaka_dining_table.empty").string
            else "$count / $capacity"
        stock.alpha = if (count == 0) 0.65f else 1f
        meter.setProgress(count.toFloat())
    }

    private fun label(text: String, x: Float, y: Float, width: Float, size: Float, align: Int = Gravity.CENTER_LEFT) =
        TextWidget(text).apply {
            layoutParams = at(x, y, width, 12f)
            textSize = size
            gravity = align
        }

    private fun at(x: Float, y: Float, width: Float, height: Float) = FrameLayoutWidget.LayoutParams()
        .width(width).height(height).gravity(Gravity.TOP_LEFT).margin(x, y, 0f, 0f)
}

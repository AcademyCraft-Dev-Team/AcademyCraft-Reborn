package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.progress
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.widget.*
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
        buttonGroupPage: RadioGroupWidget,
        buttonInv: RadioButtonWidget,
        content: FrameLayoutWidget,
        pageInv: FrameLayoutWidget
    ) {
        pageInv.apply {
            label("title", title.string, 8f, 8f, 104f, 8f)

            label(
                "range", Component.translatable("gui.academy.misaka_dining_table.range").string,
                114f, 8f, 54f, 6f, Gravity.CENTER_RIGHT
            ).alpha = 0.8f

            fill(0x99FFFFFF.toInt(), "rule") {
                lp {
                    size(160f, 1f)
                    margin(8f, 24f, 0f, 0f)
                }
            }

            label("meal", Component.translatable("item.academy.misaka_tower").string, 8f, 30f, 86f, 7f)

            stock = label("stock", "", 94f, 30f, 74f, 7f, Gravity.CENTER_RIGHT)

            for (index in 0 until MisakaDiningTableMenu.FOOD_SLOTS) {
                val slot = menu.getSlot(index)
                val top = slot.y + 22f

                fill(0xBCFFFFFF.toInt(), "rim_$index") {
                    lp {
                        size(18f, 18f)
                        margin(slot.x - 1f, top - 1f, 0f, 0f)
                    }
                }

                fill(0xDA000000.toInt(), "well_$index") {
                    lp {
                        size(16f, 16f)
                        margin(slot.x.toFloat(), top, 0f, 0f)
                    }
                }
            }

            meter = progress("capacity") {
                lp {
                    size(160f, 1.5f)
                    margin(8f, 71f, 0f, 0f)
                }

                setMax(capacity.toFloat())
                setBarColors(0x44FFFFFF, 0xFF25C4FF.toInt())
            }

            label("inventory", Component.translatable("container.inventory").string, 8f, 88f, 82f, 7f).alpha = 0.75f
        }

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

    private fun FrameLayoutWidget.label(
        id: String,
        value: String,
        left: Float,
        top: Float,
        labelWidth: Float,
        fontSize: Float,
        align: Int = Gravity.CENTER_LEFT
    ) = text(value, id) {
        lp {
            size(labelWidth, 12f)
            margin(left, top, 0f, 0f)
        }

        textSize = fontSize
        gravity = align
    }
}

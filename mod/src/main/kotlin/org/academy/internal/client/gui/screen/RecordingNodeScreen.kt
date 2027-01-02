package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.inventory.Slot
import org.academy.internal.common.world.inventory.WirelessNodeMenu
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity

abstract class RecordingNodeScreen protected constructor(inventory: Inventory, node: WirelessNodeBlockEntity) :
    WirelessNodeScreen(WirelessNodeMenu(1, inventory), inventory, Component.empty(), node) {
    override fun slotClicked(slot: Slot?, slotId: Int, buttonNum: Int, containerInput: ClickType) {
        recordClick(slotId, buttonNum, containerInput)
    }

    protected abstract fun recordClick(slotId: Int, buttonNum: Int, containerInput: ClickType)
}

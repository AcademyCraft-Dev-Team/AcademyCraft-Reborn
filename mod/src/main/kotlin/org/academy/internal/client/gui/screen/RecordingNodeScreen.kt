package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.client.gui.components.inventory.SlotWidget
import org.academy.internal.common.world.inventory.WirelessNodeMenu
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity

abstract class RecordingNodeScreen protected constructor(inventory: Inventory, node: WirelessNodeBlockEntity) :
    WirelessNodeScreen(WirelessNodeMenu(1, inventory), inventory, Component.empty(), node) {
    override fun slotClicked(slot: SlotWidget?, slotId: Int, buttonNum: Int, containerInput: ContainerInput) {
        recordClick(slotId, buttonNum, containerInput)
    }

    protected abstract fun recordClick(slotId: Int, buttonNum: Int, containerInput: ContainerInput)
}

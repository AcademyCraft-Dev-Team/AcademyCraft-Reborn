package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.util.infoRow
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.internal.common.world.inventory.EnergyMenuData
import org.academy.internal.common.world.level.block.entity.EnergyRate
import java.text.DecimalFormat

internal fun energyLabel(key: String): String = Component.translatable("gui.academy.energy.$key").string

internal fun WidgetContainer.rateRow(key: String, color: Int, total: () -> Int): () -> Unit {
    val label = infoRow(energyLabel(key), "icon_$key", color, "0 FE/t")
    val format = DecimalFormat("0.##")
    var last = -1
    return {
        val value = total()
        if (value != last) {
            last = value
            label.text = format.format(value.toDouble() / EnergyRate.WINDOW) + " FE/t"
        }
    }
}

internal fun WidgetContainer.generationRows(energy: EnergyMenuData, inactive: String): () -> Unit {
    val update = rateRow("generation", -0x9400, energy::inputTotal)
    val full = energyLabel("full")
    val missing = energyLabel(inactive)
    val status = text("", "generation_status") {
        lp { paddingLeft(8f) }

        textSize = 7f
    }
    return {
        update()
        val message = when {
            energy.storageFull() -> full
            energy.inputTotal() == 0 -> missing
            else -> ""
        }
        if (status.text != message) status.text = message
        status.visibility = if (message.isEmpty()) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
    }
}

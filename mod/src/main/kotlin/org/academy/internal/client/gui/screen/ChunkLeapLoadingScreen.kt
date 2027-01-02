package org.academy.internal.client.gui.screen

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.ReceivingLevelScreen
import java.util.function.BooleanSupplier
import net.minecraft.network.chat.Component
import org.academy.internal.client.ability.teleport.ChunkLeapTransition

class ChunkLeapLoadingScreen(loadTracker: BooleanSupplier, reason: Reason) :
    ReceivingLevelScreen(loadTracker, Reason.OTHER) {

    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        if (!ChunkLeapTransition.active()) super.renderBackground(graphics, mouseX, mouseY, partialTick)
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        if (!ChunkLeapTransition.active()) super.render(graphics, mouseX, mouseY, partialTick)
    }

    override fun updateNarratedWidget(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, LABEL)
    }

    private companion object {
        val LABEL: Component = Component.translatable("chunk_leap.transition")
    }
}

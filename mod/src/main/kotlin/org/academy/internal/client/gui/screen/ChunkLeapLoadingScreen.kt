package org.academy.internal.client.gui.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.LevelLoadingScreen
import net.minecraft.client.multiplayer.LevelLoadTracker
import net.minecraft.network.chat.Component
import org.academy.internal.client.ability.teleport.ChunkLeapTransition

class ChunkLeapLoadingScreen(loadTracker: LevelLoadTracker, reason: Reason) :
    LevelLoadingScreen(loadTracker, Reason.OTHER) {

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        if (!ChunkLeapTransition.active()) super.extractBackground(graphics, mouseX, mouseY, partialTick)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        if (!ChunkLeapTransition.active()) super.extractRenderState(graphics, mouseX, mouseY, partialTick)
    }

    override fun updateNarratedWidget(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, LABEL)
    }

    private companion object {
        val LABEL: Component = Component.translatable("chunk_leap.transition")
    }
}

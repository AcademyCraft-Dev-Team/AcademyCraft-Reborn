package org.academy.internal.client.gui.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.network.chat.Component;
import org.academy.internal.client.ability.teleport.ChunkLeapTransition;

public final class ChunkLeapLoadingScreen extends LevelLoadingScreen {
    private static final Component LABEL = Component.translatable("chunk_leap.transition");

    public ChunkLeapLoadingScreen(LevelLoadTracker loadTracker, Reason reason) {
        super(loadTracker, Reason.OTHER);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (ChunkLeapTransition.active()) return;
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (ChunkLeapTransition.active()) return;
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void updateNarratedWidget(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, LABEL);
    }
}

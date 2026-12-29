package org.academy.internal.client.gui.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.network.chat.Component;
import org.academy.internal.client.ability.teleport.ChunkLeapTransition;

import java.util.function.BooleanSupplier;

public final class ChunkLeapLoadingScreen extends ReceivingLevelScreen {
    private static final Component LABEL = Component.translatable("chunk_leap.transition");

    public ChunkLeapLoadingScreen(BooleanSupplier levelReceived, Reason reason) {
        super(levelReceived, Reason.OTHER);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (ChunkLeapTransition.active()) return;
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (ChunkLeapTransition.active()) return;
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void updateNarratedWidget(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, LABEL);
    }
}

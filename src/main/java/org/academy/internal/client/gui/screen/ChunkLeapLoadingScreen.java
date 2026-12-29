package org.academy.internal.client.gui.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.network.chat.Component;
import org.academy.internal.client.ability.teleport.ChunkLeapTransition;

/**
 * A {@link LevelLoadingScreen} that draws no terrain-loading UI, used for 区块跃迁 transitions.
 *
 * <p>A cross-dimension teleport necessarily goes through {@code ClientboundRespawnPacket} → a rebuilt
 * {@code ClientLevel} → {@code LevelLoadTracker}, and the vanilla screen is what that tracker displays
 * while it waits. Suppressing the whole tracker would break the handshake (the server waits for
 * {@code ServerboundPlayerLoadedPacket} before accepting movement), so the correct move is to keep the
 * tracker and replace only its appearance: the base class still ticks, still closes on
 * {@code isLevelReady()}, and still sends the loaded notification.
 *
 * <p>The world compositor owns the transition. Long loads fall back to normal progress feedback.
 */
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

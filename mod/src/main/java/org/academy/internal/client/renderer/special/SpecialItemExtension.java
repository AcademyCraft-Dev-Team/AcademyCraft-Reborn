package org.academy.internal.client.renderer.special;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

import java.util.function.Supplier;

public class SpecialItemExtension implements IClientItemExtensions {
    private final Supplier<BlockEntityWithoutLevelRenderer> renderer;

    public SpecialItemExtension(Supplier<BlockEntityWithoutLevelRenderer> renderer) {
        this.renderer = renderer;
    }

    @Override
    public BlockEntityWithoutLevelRenderer getCustomRenderer() {
        return renderer.get();
    }
}

package org.academy.internal.common.world.level.block;

import net.minecraft.world.level.block.GlowLichenBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.material.PushReaction;

public final class ImagPhaseLichenBlock extends GlowLichenBlock {

    public ImagPhaseLichenBlock(Properties properties) {
        super(properties
                .replaceable()
                .noCollision()
                .strength(0.2F)
                .sound(BlockSoundSets.VINE)
                .lightLevel(GlowLichenBlock.emission(7))
                .ignitedByLava()
                .pushReaction(PushReaction.POPPED));
    }

}

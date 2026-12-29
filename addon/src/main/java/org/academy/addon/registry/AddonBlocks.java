package org.academy.addon.registry;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);

    public static final DeferredHolder<Block, DarkmatterConfigurableBlock> DARKMATTER_BLOCK =
            BLOCKS.registerBlock(
                    "darkmatter_block",
                    DarkmatterConfigurableBlock::new,
                    () -> BlockBehaviour.Properties.of()
                            .dynamicShape().noOcclusion()
                            .strength(5.0f, 30.0f)
                            .sound(BlockSoundSets.AMETHYST_BLOCK)
            );

    private AddonBlocks() {
    }
}

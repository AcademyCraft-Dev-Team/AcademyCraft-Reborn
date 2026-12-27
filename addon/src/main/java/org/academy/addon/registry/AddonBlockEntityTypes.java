package org.academy.addon.registry;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.world.level.block.entity.DarkmatterBlockEntity;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonBlockEntityTypes {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DarkmatterBlockEntity>> DARKMATTER_BLOCK =
            BLOCK_ENTITY_TYPES.register(
                    "darkmatter_block",
                    () -> BlockEntityType.Builder.of(
                            DarkmatterBlockEntity::new,
                            AddonBlocks.DARKMATTER_BLOCK.get()
                    ).build(null)
            );

    private AddonBlockEntityTypes() {
    }
}

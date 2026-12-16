package org.academy.internal.common.world.level.block.entity;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.internal.common.world.level.block.Blocks;

import static org.academy.AcademyCraft.MOD_ID;

public final class BlockEntityTypes {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(BuiltInRegistries.BLOCK_ENTITY_TYPE, MOD_ID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WirelessNodeBlockEntity>> WIRELESS_NODE =
            BLOCK_ENTITY_TYPES.register(
                    "wireless_node",
                    () -> new BlockEntityType<>(
                            WirelessNodeBlockEntity::new,
                            Blocks.WIRELESS_NODE.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindGenBaseBlockEntity>> WIND_GEN_BASE =
            BLOCK_ENTITY_TYPES.register(
                    "wind_gen_base",
                    () -> new BlockEntityType<>(
                            WindGenBaseBlockEntity::new,
                            Blocks.WIND_GEN_BASE.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindGenTopBlockEntity>> WIND_GEN_TOP =
            BLOCK_ENTITY_TYPES.register(
                    "wind_gen_top",
                    () -> new BlockEntityType<>(
                            WindGenTopBlockEntity::new,
                            Blocks.WIND_GEN_TOP.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindGenPillarBlockEntity>> WIND_GEN_PILLAR =
            BLOCK_ENTITY_TYPES.register(
                    "wind_gen_pillar",
                    () -> new BlockEntityType<>(
                            WindGenPillarBlockEntity::new,
                            Blocks.WIND_GEN_PILLAR.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AbilityDeveloperBlockEntity>> ABILITY_DEVELOPER =
            BLOCK_ENTITY_TYPES.register(
                    "ability_developer",
                    () -> new BlockEntityType<>(
                            AbilityDeveloperBlockEntity::new,
                            Blocks.ABILITY_DEVELOPER.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OmniCraftingTableBlockEntity>> OMNI_CRAFTING_TABLE =
            BLOCK_ENTITY_TYPES.register(
                    "omni_crafting_table",
                    () -> new BlockEntityType<>(
                            OmniCraftingTableBlockEntity::new,
                            Blocks.OMNI_CRAFTING_TABLE.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CatEngineBlockEntity>> CAT_ENGINE =
            BLOCK_ENTITY_TYPES.register(
                    "cat_engine",
                    () -> new BlockEntityType<>(
                            CatEngineBlockEntity::new,
                            Blocks.CAT_ENGINE.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SolarGenBlockEntity>> SOLAR_GEN =
            BLOCK_ENTITY_TYPES.register(
                    "solar_gen",
                    () -> new BlockEntityType<>(
                            SolarGenBlockEntity::new,
                            Blocks.SOLAR_GEN.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SolarGenBlockEntity>> GEOTHERMAL_GEN =
            BLOCK_ENTITY_TYPES.register("geothermal_gen",
                    () -> new BlockEntityType<>(SolarGenBlockEntity::new, Blocks.GEOTHERMAL_GEN.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AerospaceSignalCabinBlockEntity>> AEROSPACE_SIGNAL_CABIN =
            BLOCK_ENTITY_TYPES.register(
                    "aerospace_signal_cabin",
                    () -> new BlockEntityType<>(
                            AerospaceSignalCabinBlockEntity::new,
                            Blocks.AEROSPACE_SIGNAL_CABIN.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SatelliteLaunchPadBlockEntity>> SATELLITE_LAUNCH_PAD =
            BLOCK_ENTITY_TYPES.register(
                    "satellite_launch_pad",
                    () -> new BlockEntityType<>(
                            SatelliteLaunchPadBlockEntity::new,
                            Blocks.SATELLITE_LAUNCH_PAD.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EnergyLaserTowerBlockEntity>> ENERGY_LASER_TOWER =
            BLOCK_ENTITY_TYPES.register(
                    "energy_laser_tower",
                    () -> new BlockEntityType<>(
                            EnergyLaserTowerBlockEntity::new,
                            Blocks.ENERGY_LASER_TOWER.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HibernationPodBlockEntity>> HIBERNATION_POD =
            BLOCK_ENTITY_TYPES.register(
                    "hibernation_pod",
                    () -> new BlockEntityType<>(
                            HibernationPodBlockEntity::new,
                            Blocks.HIBERNATION_POD.get()
                    )
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MisakaDiningTableBlockEntity>> MISAKA_DINING_TABLE =
            BLOCK_ENTITY_TYPES.register("misaka_dining_table", () -> new BlockEntityType<>(
                    MisakaDiningTableBlockEntity::new, Blocks.MISAKA_DINING_TABLE.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DarkmatterBlockEntity>> DARKMATTER_BLOCK =
            BLOCK_ENTITY_TYPES.register(
                    "darkmatter_block",
                    () -> new BlockEntityType<>(
                            DarkmatterBlockEntity::new,
                            Blocks.DARKMATTER_BLOCK.get()
                    )
            );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<InertAimDiffusionFieldBlockEntity>> INERT_AIM_DIFFUSION_FIELD =
            BLOCK_ENTITY_TYPES.register("inert_aim_diffusion_field", () -> new BlockEntityType<>(
                    InertAimDiffusionFieldBlockEntity::new, Blocks.INERT_AIM_DIFFUSION_FIELD.get()));

    private BlockEntityTypes() {
    }
}

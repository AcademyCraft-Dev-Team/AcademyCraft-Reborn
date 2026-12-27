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
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<InertAimDiffusionFieldBlockEntity>> INERT_AIM_DIFFUSION_FIELD =
            BLOCK_ENTITY_TYPES.register("inert_aim_diffusion_field", () -> BlockEntityType.Builder.of(
                    InertAimDiffusionFieldBlockEntity::new, Blocks.INERT_AIM_DIFFUSION_FIELD.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HibernationPodBlockEntity>> HIBERNATION_POD =
            BLOCK_ENTITY_TYPES.register(
                    "hibernation_pod",
                    () -> BlockEntityType.Builder.of(
                            HibernationPodBlockEntity::new,
                            Blocks.HIBERNATION_POD.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WirelessNodeBlockEntity>> WIRELESS_NODE =
            BLOCK_ENTITY_TYPES.register(
                    "wireless_node",
                    () -> BlockEntityType.Builder.of(
                            WirelessNodeBlockEntity::new,
                            Blocks.WIRELESS_NODE.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindGenBaseBlockEntity>> WIND_GEN_BASE =
            BLOCK_ENTITY_TYPES.register(
                    "wind_gen_base",
                    () -> BlockEntityType.Builder.of(
                            WindGenBaseBlockEntity::new,
                            Blocks.WIND_GEN_BASE.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindGenTopBlockEntity>> WIND_GEN_TOP =
            BLOCK_ENTITY_TYPES.register(
                    "wind_gen_top",
                    () -> BlockEntityType.Builder.of(
                            WindGenTopBlockEntity::new,
                            Blocks.WIND_GEN_TOP.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindGenPillarBlockEntity>> WIND_GEN_PILLAR =
            BLOCK_ENTITY_TYPES.register(
                    "wind_gen_pillar",
                    () -> BlockEntityType.Builder.of(
                            WindGenPillarBlockEntity::new,
                            Blocks.WIND_GEN_PILLAR.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AbilityDeveloperBlockEntity>> ABILITY_DEVELOPER =
            BLOCK_ENTITY_TYPES.register(
                    "ability_developer",
                    () -> BlockEntityType.Builder.of(
                            AbilityDeveloperBlockEntity::new,
                            Blocks.ABILITY_DEVELOPER.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OmniCraftingTableBlockEntity>> OMNI_CRAFTING_TABLE =
            BLOCK_ENTITY_TYPES.register(
                    "omni_crafting_table",
                    () -> BlockEntityType.Builder.of(
                            OmniCraftingTableBlockEntity::new,
                            Blocks.OMNI_CRAFTING_TABLE.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CatEngineBlockEntity>> CAT_ENGINE =
            BLOCK_ENTITY_TYPES.register(
                    "cat_engine",
                    () -> BlockEntityType.Builder.of(
                            CatEngineBlockEntity::new,
                            Blocks.CAT_ENGINE.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SolarGenBlockEntity>> SOLAR_GEN =
            BLOCK_ENTITY_TYPES.register(
                    "solar_gen",
                    () -> BlockEntityType.Builder.of(
                            SolarGenBlockEntity::new,
                            Blocks.SOLAR_GEN.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SolarGenBlockEntity>> GEOTHERMAL_GEN =
            BLOCK_ENTITY_TYPES.register("geothermal_gen",
                    () -> BlockEntityType.Builder.of(SolarGenBlockEntity::new, Blocks.GEOTHERMAL_GEN.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AerospaceSignalCabinBlockEntity>> AEROSPACE_SIGNAL_CABIN =
            BLOCK_ENTITY_TYPES.register(
                    "aerospace_signal_cabin",
                    () -> BlockEntityType.Builder.of(
                            AerospaceSignalCabinBlockEntity::new,
                            Blocks.AEROSPACE_SIGNAL_CABIN.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SatelliteLaunchPadBlockEntity>> SATELLITE_LAUNCH_PAD =
            BLOCK_ENTITY_TYPES.register(
                    "satellite_launch_pad",
                    () -> BlockEntityType.Builder.of(
                            SatelliteLaunchPadBlockEntity::new,
                            Blocks.SATELLITE_LAUNCH_PAD.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EnergyLaserTowerBlockEntity>> ENERGY_LASER_TOWER =
            BLOCK_ENTITY_TYPES.register(
                    "energy_laser_tower",
                    () -> BlockEntityType.Builder.of(
                            EnergyLaserTowerBlockEntity::new,
                            Blocks.ENERGY_LASER_TOWER.get()
                    ).build(null)
            );
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MisakaDiningTableBlockEntity>> MISAKA_DINING_TABLE =
            BLOCK_ENTITY_TYPES.register("misaka_dining_table", () -> BlockEntityType.Builder.of(
                    MisakaDiningTableBlockEntity::new, Blocks.MISAKA_DINING_TABLE.get()).build(null));

    private BlockEntityTypes() {
    }
}

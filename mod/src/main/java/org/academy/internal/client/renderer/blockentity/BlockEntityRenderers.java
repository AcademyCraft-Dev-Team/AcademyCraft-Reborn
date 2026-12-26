package org.academy.internal.client.renderer.blockentity;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;

public final class BlockEntityRenderers {
    private BlockEntityRenderers() {
    }

    public static void register(IEventBus bus) {
        var renderers = DependentDeferredRegister.createBlockEntityRenderers(AcademyCraft.MOD_ID);
        renderers.registerRenderer(BlockEntityTypes.INERT_AIM_DIFFUSION_FIELD,
                _ -> new InertAimDiffusionFieldRenderer());
        renderers.registerRenderer(BlockEntityTypes.HIBERNATION_POD, HibernationPodRenderer::new);
        renderers.registerRenderer(BlockEntityTypes.ENERGY_LASER_TOWER,
                EnergyLaserTowerRenderer::new);
        renderers.registerRenderer(BlockEntityTypes.MISAKA_DINING_TABLE,
                MisakaDiningTableRenderer::new);
        renderers.registerRenderer(BlockEntityTypes.AEROSPACE_SIGNAL_CABIN,
                AerospaceSignalCabinRenderer::new);
        renderers.registerRenderer(BlockEntityTypes.SATELLITE_LAUNCH_PAD,
                SatelliteLaunchPadRenderer::new);
        renderers.registerRenderer(BlockEntityTypes.WIND_GEN_TOP,
                _ -> WindGenTopRenderer.INSTANCE);
        renderers.registerRenderer(BlockEntityTypes.ABILITY_DEVELOPER,
                _ -> AbilityDeveloperRenderer.INSTANCE
        );
        renderers.registerRenderer(BlockEntityTypes.WIRELESS_NODE,
                _ -> WirelessNodeRenderer.INSTANCE);
        renderers.registerRenderer(BlockEntityTypes.OMNI_CRAFTING_TABLE,
                _ -> OmniCraftingTableRenderer.INSTANCE);
        renderers.registerRenderer(BlockEntityTypes.CAT_ENGINE,
                _ -> CatEngineRenderer.INSTANCE);
        renderers.registerRenderer(BlockEntityTypes.WIND_GEN_BASE,
                _ -> WindGenBaseRenderer.INSTANCE);
        renderers.registerRenderer(BlockEntityTypes.WIND_GEN_PILLAR,
                _ -> WindGenPillarRenderer.INSTANCE);
        renderers.registerRenderer(BlockEntityTypes.SOLAR_GEN,
                _ -> SolarGenRenderer.INSTANCE);
        renderers.register(bus);
    }
}

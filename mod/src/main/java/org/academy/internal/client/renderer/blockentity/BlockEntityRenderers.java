package org.academy.internal.client.renderer.blockentity;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;

@EventBusSubscriber(Dist.CLIENT)
public final class BlockEntityRenderers {
    private BlockEntityRenderers() {
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(BlockEntityTypes.INERT_AIM_DIFFUSION_FIELD.get(),
                unused -> new InertAimDiffusionFieldRenderer());
        event.registerBlockEntityRenderer(BlockEntityTypes.HIBERNATION_POD.get(), HibernationPodRenderer::new);
        event.registerBlockEntityRenderer(BlockEntityTypes.ENERGY_LASER_TOWER.get(),
                EnergyLaserTowerRenderer::new);
        event.registerBlockEntityRenderer(BlockEntityTypes.MISAKA_DINING_TABLE.get(),
                MisakaDiningTableRenderer::new);
        event.registerBlockEntityRenderer(BlockEntityTypes.AEROSPACE_SIGNAL_CABIN.get(),
                AerospaceSignalCabinRenderer::new);
        event.registerBlockEntityRenderer(BlockEntityTypes.SATELLITE_LAUNCH_PAD.get(),
                SatelliteLaunchPadRenderer::new);
        event.registerBlockEntityRenderer(BlockEntityTypes.WIND_GEN_TOP.get(),
                unused -> WindGenTopRenderer.INSTANCE);
        event.registerBlockEntityRenderer(BlockEntityTypes.ABILITY_DEVELOPER.get(),
                unused -> AbilityDeveloperRenderer.INSTANCE
        );
        event.registerBlockEntityRenderer(BlockEntityTypes.WIRELESS_NODE.get(),
                unused -> WirelessNodeRenderer.INSTANCE);
        event.registerBlockEntityRenderer(BlockEntityTypes.OMNI_CRAFTING_TABLE.get(),
                unused -> OmniCraftingTableRenderer.INSTANCE);
        event.registerBlockEntityRenderer(BlockEntityTypes.CAT_ENGINE.get(),
                unused -> CatEngineRenderer.INSTANCE);
        event.registerBlockEntityRenderer(BlockEntityTypes.WIND_GEN_BASE.get(),
                unused -> WindGenBaseRenderer.INSTANCE);
        event.registerBlockEntityRenderer(BlockEntityTypes.WIND_GEN_PILLAR.get(),
                unused -> WindGenPillarRenderer.INSTANCE);
        event.registerBlockEntityRenderer(BlockEntityTypes.SOLAR_GEN.get(),
                unused -> SolarGenRenderer.INSTANCE);
    }
}

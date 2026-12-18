package org.academy.internal.client.render.vfxgraph;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistrationEvent;

@EventBusSubscriber(Dist.CLIENT)
public final class ParticleLayerCatalog {
    private ParticleLayerCatalog() {
    }

    @SubscribeEvent
    public static void onRegisterVfxBlocks(VfxBlockRegistrationEvent event) {
        var layers = event.layers();
        layers.register("smoke", (byte) 1);
        layers.register("plasma_core", (byte) 2);
        layers.register("plasma_halo", (byte) 3);
        layers.register("trail_white", (byte) 4);
        layers.register("trail_plasma", (byte) 5);
        layers.register("ion_spark", (byte) 6);
        layers.register("impact_core", (byte) 7);
        layers.register("plasma_mote", (byte) 8);
        layers.register("wind_volume", (byte) 9);
        layers.register("wind_dust", (byte) 10);
        layers.register("impact_mono", (byte) 11);
        layers.register("sky_cloud", (byte) 12);
        layers.register("sky_halo", (byte) 13);
        layers.register("iron_sand", (byte) 14);
        layers.register("material_fan", (byte) 15);
        layers.register("feather", (byte) 16);
        layers.register("lamina", (byte) 17);
        layers.register("stars", (byte) 18);
        layers.register("twin_star", (byte) 19);
        layers.register("motes", (byte) 20);
        layers.register("ring", (byte) 21);
        layers.register("shards", (byte) 22);
        layers.register("shell", (byte) 23);
        layers.register("sparks", (byte) 24);
        layers.register("wave", (byte) 25);
        layers.register("slash_inner", (byte) 26);
        layers.register("slash_outer", (byte) 27);
        layers.register("cloud", (byte) 28);
    }
}

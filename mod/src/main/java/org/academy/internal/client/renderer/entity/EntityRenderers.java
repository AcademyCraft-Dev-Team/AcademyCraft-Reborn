package org.academy.internal.client.renderer.entity;

import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import org.academy.AcademyCraft;
import org.academy.internal.client.render.erosion.ErosionFragmentRenderer;
import org.academy.internal.common.world.entity.EntityTypes;

public final class EntityRenderers {
    private EntityRenderers() {
    }

    public static void register(IEventBus bus) {
        var renderers = DependentDeferredRegister.createEntityRenderers(AcademyCraft.MOD_ID);
        renderers.registerRenderer(EntityTypes.MISAKA_SISTER, MisakaSisterRenderer::new);
        renderers.registerRenderer(EntityTypes.RELAY_SATELLITE, RelaySatelliteRenderer::new);
        renderers.registerRenderer(EntityTypes.ORBITAL_STRIKE_PROXY, OrbitalStrikeProxyRenderer::new);
        renderers.registerRenderer(EntityTypes.EROSION_FRAGMENT, ErosionFragmentRenderer::new);
        renderers.registerRenderer(EntityTypes.THROWN_COIN, ThrownCoinRenderer::new);
        renderers.registerRenderer(EntityTypes.PAPER_AIRPLANE,
                context -> new ThrownItemRenderer<>(context, 0.75f, true));
        renderers.registerRenderer(EntityTypes.MAGNETIC_HOOK,
                context -> new ThrownItemRenderer<>(context, 0.6f, false));
        renderers.registerRenderer(EntityTypes.HIGH_SPEED_JET_NOZZLE,
                HighSpeedJetNozzleRenderer::new);
        renderers.registerRenderer(EntityTypes.RAILGUN_RAY, RailgunRayRenderer::new);
        renderers.registerRenderer(EntityTypes.PLASMA, PlasmaRenderer::new);
        renderers.registerRenderer(EntityTypes.ARC, ArcRenderer::new);
        renderers.registerRenderer(EntityTypes.MAGNETIC_WEAPON_BLADE, MagneticWeaponBladeRenderer::new);
        renderers.registerRenderer(EntityTypes.LIGHT_ORB, LightOrbRenderer::new);
        renderers.registerRenderer(EntityTypes.HIGH_SPEED_ELECTRON_BEAM, NoopRenderer::new);
        renderers.registerRenderer(EntityTypes.GLOW_CIRCLE, NoopRenderer::new);
        renderers.registerRenderer(EntityTypes.KINETIC_SHOCKWAVE, KineticShockwaveRenderer::new);
        renderers.registerRenderer(EntityTypes.SMOKE, SmokeRenderer::new);
        renderers.registerRenderer(EntityTypes.CLEANING_ROBOT, CleaningRobotRenderer::new);
        renderers.registerRenderer(EntityTypes.NATIVE_STRUCTURE_PROJECTION, NativeStructureProjectionRenderer::new);
        renderers.registerRenderer(EntityTypes.BLOCK_STRUCTURE, BlockStructureRenderer::new);
        renderers.register(bus);
    }
}

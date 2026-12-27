package org.academy.internal.common.world.entity;

import java.util.function.UnaryOperator;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.OrbitalStrikeProxyEntity;
import org.academy.internal.common.world.entity.misaka.RelaySatelliteEntity;
import org.academy.internal.common.world.entity.projectile.MagneticHook;
import org.academy.internal.common.world.entity.projectile.PaperAirplane;
import org.academy.internal.common.world.entity.projectile.ThrownCoin;
import org.academy.internal.common.world.entity.skill.*;
import org.academy.internal.common.world.entity.structure.BlockStructureEntity;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.academy.internal.common.world.entity.vehicle.CleaningRobot;

import static org.academy.AcademyCraft.MOD_ID;

public class EntityTypes {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);

    private static <T extends Entity> DeferredHolder<EntityType<?>, EntityType<T>> registerEntityType(
            String name, EntityType.EntityFactory<T> factory, MobCategory category) {
        return registerEntityType(name, factory, category, UnaryOperator.identity());
    }

    private static <T extends Entity> DeferredHolder<EntityType<?>, EntityType<T>> registerEntityType(
            String name, EntityType.EntityFactory<T> factory, MobCategory category,
            UnaryOperator<EntityType.Builder<T>> configure) {
        return ENTITY_TYPES.register(name, () -> configure.apply(EntityType.Builder.of(factory, category)).build(MOD_ID + ":" + name));
    }

    public static final DeferredHolder<EntityType<?>, EntityType<ErosionFragment>> EROSION_FRAGMENT =
            registerEntityType("erosion_fragment", ErosionFragment::new,
                    MobCategory.MISC, builder -> builder.sized(.5f, .5f).clientTrackingRange(10).updateInterval(1).noSave().noSummon());
    public static final DeferredHolder<EntityType<?>, EntityType<ThrownCoin>> THROWN_COIN =
            registerEntityType(
                    "thrown_coin", ThrownCoin::new, MobCategory.MISC,
                    thrownCoinBuilder ->
                            thrownCoinBuilder.sized(0.25f, 0.25f)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<PaperAirplane>> PAPER_AIRPLANE =
            registerEntityType(
                    "paper_airplane", PaperAirplane::new, MobCategory.MISC,
                    builder -> builder.sized(0.45f, 0.12f).clientTrackingRange(64).updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<MagneticHook>> MAGNETIC_HOOK =
            registerEntityType(
                    "magnetic_hook", MagneticHook::new, MobCategory.MISC,
                    builder -> builder.sized(0.55f, 0.55f).clientTrackingRange(96).updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<HighSpeedJetNozzle>> HIGH_SPEED_JET_NOZZLE =
            registerEntityType(
                    "high_speed_jet_nozzle", HighSpeedJetNozzle::new, MobCategory.MISC,
                    builder -> builder.sized(0.4f, 0.4f)
                            .clientTrackingRange(96).updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<RailgunRay>> RAILGUN_RAY =
            registerEntityType(
                    "railgun_ray", RailgunRay::new, MobCategory.MISC
            );
    public static final DeferredHolder<EntityType<?>, EntityType<Plasma>> PLASMA =
            registerEntityType(
                    "plasma", Plasma::new, MobCategory.MISC,
                    builder -> builder.sized(1.0f, 1.0f).clientTrackingRange(160).updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<Arc>> ARC =
            registerEntityType(
                    "arc", Arc::new, MobCategory.MISC
            );
    public static final DeferredHolder<EntityType<?>, EntityType<HighSpeedElectronBeam>> HIGH_SPEED_ELECTRON_BEAM =
            registerEntityType(
                    "high_speed_electron_beam", HighSpeedElectronBeam::new, MobCategory.MISC,
                    builder -> builder.clientTrackingRange(10).updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<MagneticWeaponBlade>> MAGNETIC_WEAPON_BLADE =
            registerEntityType(
                    "magnetic_weapon_blade", MagneticWeaponBlade::new, MobCategory.MISC,
                    builder -> builder.sized(0.25f, 0.25f).clientTrackingRange(48).updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<LightOrb>> LIGHT_ORB =
            registerEntityType(
                    "light_orb", LightOrb::new, MobCategory.MISC
            );
    public static final DeferredHolder<EntityType<?>, EntityType<GlowCircle>> GLOW_CIRCLE =
            registerEntityType(
                    "glow_circle", GlowCircle::new, MobCategory.MISC
            );
    public static final DeferredHolder<EntityType<?>, EntityType<KineticShockwave>> KINETIC_SHOCKWAVE =
            registerEntityType(
                    "kinetic_shockwave", KineticShockwave::new, MobCategory.MISC,
                    builder -> builder.sized(0.1f, 0.1f).clientTrackingRange(64).updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<Smoke>> SMOKE =
            registerEntityType(
                    "smoke", Smoke::new, MobCategory.MISC);
    public static final DeferredHolder<EntityType<?>, EntityType<CleaningRobot>> CLEANING_ROBOT =
            registerEntityType(
                    "cleaning_robot", CleaningRobot::new, MobCategory.MISC
            );
    public static final DeferredHolder<EntityType<?>, EntityType<BlockStructureEntity>> BLOCK_STRUCTURE =
            registerEntityType(
                    "block_structure",
                    BlockStructureEntity::new,
                    MobCategory.MISC,
                    builder -> builder.sized(1.0f, 1.0f)
                            .clientTrackingRange(160)
                            .updateInterval(1)
            );
    public static final DeferredHolder<EntityType<?>, EntityType<MisakaSisterEntity>> MISAKA_SISTER =
            registerEntityType(
                    "misaka_sister", MisakaSisterEntity::new, MobCategory.CREATURE,
                    builder -> builder.sized(0.6f * MisakaSisterEntity.STEVE_SCALE, 1.8f * MisakaSisterEntity.STEVE_SCALE)
                            .clientTrackingRange(10).updateInterval(3));
    public static final DeferredHolder<EntityType<?>, EntityType<RelaySatelliteEntity>> RELAY_SATELLITE =
            registerEntityType(
                    "relay_satellite", RelaySatelliteEntity::new, MobCategory.MISC,
                    builder -> builder.sized(0.8f, 0.8f).clientTrackingRange(256).updateInterval(2));
    public static final DeferredHolder<EntityType<?>, EntityType<OrbitalStrikeProxyEntity>> ORBITAL_STRIKE_PROXY =
            registerEntityType(
                    "orbital_strike_proxy", OrbitalStrikeProxyEntity::new, MobCategory.MISC,

                    builder -> builder.sized(0.8f, 0.8f).clientTrackingRange(256).updateInterval(2));

    public static final DeferredHolder<EntityType<?>, EntityType<NativeStructureProjectionEntity>> NATIVE_STRUCTURE_PROJECTION =
            registerEntityType(
                    "native_structure_projection", NativeStructureProjectionEntity::new, MobCategory.MISC,
                    builder -> builder.sized(1.0f, 1.0f).noSave().noSummon()
                            .clientTrackingRange(10).updateInterval(1)
            );

    private EntityTypes() {
    }
}

package org.academy.addon.registry;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;
import org.academy.addon.common.world.entity.projectile.DarkmatterCreatureProjectile;
import org.academy.addon.common.world.entity.projectile.DarkmatterFeatherProjectile;
import org.academy.addon.common.world.entity.projectile.DarkmatterSpearProjectile;
import org.academy.addon.common.world.entity.skill.DarkmatterCutSlash;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonEntityTypes {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<DarkmatterCutSlash>> DARKMATTER_CUT_SLASH =
            ENTITY_TYPES.register("darkmatter_cut_slash", () -> EntityType.Builder.<DarkmatterCutSlash>of(
                            DarkmatterCutSlash::new, MobCategory.MISC)
                    .sized(0.1f, 0.1f).clientTrackingRange(64).updateInterval(1).build(MOD_ID + ":darkmatter_cut_slash"));
    public static final DeferredHolder<EntityType<?>, EntityType<DarkmatterFeatherProjectile>> DARKMATTER_FEATHER_PROJECTILE =
            ENTITY_TYPES.register("darkmatter_feather_projectile", () -> EntityType.Builder.<DarkmatterFeatherProjectile>of(
                            DarkmatterFeatherProjectile::new, MobCategory.MISC)
                    .sized(0.18f, 0.18f).clientTrackingRange(64).updateInterval(1).build(MOD_ID + ":darkmatter_feather_projectile"));
    public static final DeferredHolder<EntityType<?>, EntityType<DarkmatterCreatureProjectile>> DARKMATTER_CREATURE_PROJECTILE =
            ENTITY_TYPES.register("darkmatter_creature_projectile", () -> EntityType.Builder.<DarkmatterCreatureProjectile>of(
                            DarkmatterCreatureProjectile::new, MobCategory.MISC)
                    .sized(0.22f, 0.22f).clientTrackingRange(96).updateInterval(1).build(MOD_ID + ":darkmatter_creature_projectile"));
    public static final DeferredHolder<EntityType<?>, EntityType<DarkmatterSpearProjectile>> DARKMATTER_SPEAR_PROJECTILE =
            ENTITY_TYPES.register("darkmatter_spear_projectile", () -> EntityType.Builder.<DarkmatterSpearProjectile>of(
                            DarkmatterSpearProjectile::new, MobCategory.MISC)
                    .sized(0.25f, 0.25f).clientTrackingRange(64).updateInterval(1).build(MOD_ID + ":darkmatter_spear_projectile"));
    public static final DeferredHolder<EntityType<?>, EntityType<DarkmatterBeetle>> DARKMATTER_BEETLE =
            ENTITY_TYPES.register("darkmatter_beetle", () -> EntityType.Builder.<DarkmatterBeetle>of(
                            DarkmatterBeetle::new, MobCategory.MISC)
                    .sized(0.55f, 0.4f).clientTrackingRange(48).updateInterval(2).build(MOD_ID + ":darkmatter_beetle"));

    private AddonEntityTypes() {
    }
}

package org.academy.api.server.ability.meltdowner;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyBeamEffects;
import org.academy.api.common.structure.upgrade.StructureDropHandler;
import org.jspecify.annotations.Nullable;

public final class BeamMeltEffects {
    private BeamMeltEffects() {
    }

    public static double perforate(ServerLevel level, ServerPlayer actor, Vec3 start, Vec3 end, float radius, int tier) {
        return AcademyBeamEffects.perforate(level, actor, start, end, radius, tier);
    }

    public static double breakPath(ServerLevel level, ServerPlayer breaker, Vec3 start, Vec3 end, float radius,
                                   int tier, boolean drops, boolean particles, boolean canBlock, boolean simulate,
                                   @Nullable StructureDropHandler loot) {
        return AcademyBeamEffects.breakPath(level, breaker, start, end, radius, tier, drops, particles, canBlock, simulate, loot);
    }

    public static void meltHit(ServerLevel level, LivingEntity target, Vec3 start, Vec3 end, float radius) {
        AcademyBeamEffects.meltHit(level, target, start, end, radius);
    }

    public static boolean contacts(Entity target, Vec3 start, Vec3 end, float radius) {
        return AcademyBeamEffects.contacts(target, start, end, radius);
    }

    public static void hit(ServerLevel level, LivingEntity target, Vec3 start, Vec3 end) {
        AcademyBeamEffects.hit(level, target, start, end);
    }
}

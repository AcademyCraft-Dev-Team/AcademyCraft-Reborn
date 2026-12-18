package org.academy.api.server.ability;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.Skill;

import java.util.function.Supplier;

public interface SkillActions {
    boolean tryAutomatedAttackVectorBlast(ServerPlayer player);

    boolean isActiveVectorDeviation(ServerPlayer player);

    boolean isActiveVectorReflection(ServerPlayer player);

    void spawnGlowCircle(ServerPlayer player, Vec3 direction, Vec3 position);

    boolean tryPlayReflectionSound(LivingEntity player);

    boolean tryAutomatedAttackRejectingWind(ServerPlayer player);

    void refreshFlightPermission(ServerPlayer player);

    void spawnShieldInterceptRing(ServerLevel level, Vec3 center, Vec3 direction);

    boolean tryAutomatedAttackArcGenerate(ServerPlayer player);

    <T> T callWithoutOutputAdjustment(Supplier<T> action);

    void runWithoutOutputAdjustment(Runnable action);

    boolean isOutputAdjustmentBypassed();

    boolean tryAutomatedAttackSingleHighSpeedElectronBeam(ServerPlayer player);

    void setPassives(LivingEntity subject, boolean enabled);

    Skill vectorBlast();

    Skill arcGenerate();

    Skill singleHighSpeedElectronBeam();

    Skill rejectingWind();

    Skill flight();

    Skill stormWing();

    Skill blackWing();

    Skill whiteWing();

    Skill platinumWing();

    Skill outputControl();

    AbilityCategory accelerator();

    AbilityCategory electromaster();

    AbilityCategory meltdowner();

    AbilityCategory aeromanip();
}

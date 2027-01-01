package org.academy;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.external.*;
import org.academy.api.server.effect.EntityCutEffects;
import org.academy.internal.common.ability.aeromanip.skills.lv1.LaminarBuffer;
import org.academy.internal.common.ability.external.ExternalAbilityRuntime;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.server.ability.SkillCastPoseRuntime;
import org.academy.internal.server.effect.EntityCutEffectRuntime;

import java.util.Optional;

public final class AcademyAbilityEffects {
    private AcademyAbilityEffects() {
    }

    public static void syncAttributes(ServerPlayer player) {
        PlayerAttributeRuntime.syncPlayer(player);
    }

    public static EntityCutEffects.PreparedCut prepare(LivingEntity target, CutPlane plane) {
        return EntityCutEffectRuntime.prepare(target, plane);
    }

    public static void triggerPose(LivingEntity actor, SkillCastPoseId pose, int durationTicks,
                                   float rollRadians, boolean mirrorHand) {
        SkillCastPoseRuntime.trigger(actor, pose, durationTicks, rollRadians, mirrorHand);
    }

    public static void setLoopPose(LivingEntity actor, SkillCastPoseId pose, Class<?> source, boolean active) {
        SkillCastPoseRuntime.setLoop(actor, pose, source, active);
    }

    public static void beginChargePose(LivingEntity actor, SkillCastPoseId pose, Class<?> source,
                                       float initialProgress) {
        SkillCastPoseRuntime.beginCharge(actor, pose, source, initialProgress);
    }

    public static void updateChargePose(LivingEntity actor, SkillCastPoseId pose, Class<?> source, float progress) {
        SkillCastPoseRuntime.updateCharge(actor, pose, source, progress);
    }

    public static void endChargePose(LivingEntity actor, SkillCastPoseId pose, Class<?> source) {
        SkillCastPoseRuntime.endCharge(actor, pose, source);
    }

    public static void releaseChargePose(LivingEntity actor, SkillCastPoseId chargePose, Class<?> source,
                                         SkillCastPoseId releasePose, int durationTicks, float rollRadians,
                                         boolean mirrorHand) {
        SkillCastPoseRuntime.releaseFromCharge(actor, chargePose, source, releasePose, durationTicks, rollRadians, mirrorHand);
    }

    public static void clearPose(LivingEntity actor) {
        SkillCastPoseRuntime.clear(actor);
    }

    public static boolean place(ServerPlayer caster, BlockPos position) {
        return LaminarBuffer.Server.tryPlacePlatform(caster, position);
    }

    public static boolean placePrecision(ServerPlayer caster, ProgramBlockPosition position) {
        return LaminarBuffer.Server.tryPlacePrecisionPlatform(caster, position);
    }

    public static void registerProvider(ExternalAbilityProvider provider) {
        ExternalAbilityRuntime.register(provider);
    }

    public static Optional<ExternalAbilityDescriptor> describe(AbilityActorContext actor,
                                                               ExternalAbilityRequest request) {
        return ExternalAbilityRuntime.describe(actor, request);
    }

    public static ExternalAbilityPlan prepare(AbilityActorContext actor, ExternalAbilityAuthority authority,
                                              ExternalAbilityRequest request) {
        return ExternalAbilityRuntime.prepare(actor, authority, request);
    }
}

package org.academy.api.server.ability;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.server.ability.SkillCastPoseRuntime;

public final class AbilityCastPresentation {
    private AbilityCastPresentation() {
    }

    public static void showCharge(ServerPlayer player, Skill skill, long ticks, long fullTicks) {
        showCharge(player, skill, ticks, fullTicks, 1);
    }

    public static void showCharge(ServerPlayer player, Skill skill, long ticks, long fullTicks, int stages) {
        if (fullTicks <= 0 || ticks <= 0) return;
        Component label;
        if (ticks >= fullTicks) {
            if (ticks != fullTicks && player.tickCount % 20 != 0) return;
            label = Component.translatable("hud.academy.aeromanip_charge.full");
        } else {
            if (ticks != 1 && ticks % 4 != 0) return;
            var percent = ticks * 100 / fullTicks + "%";
            label = stages > 1 ? Component.translatable("hud.academy.charge.stage",
                    ticks * stages / fullTicks, stages, percent) : Component.literal(percent);
        }
        player.sendOverlayMessage(Component.translatable("hud.academy.aeromanip_charge",
                Component.translatable(skill.getDescriptionId()), label));
    }

    public static void triggerPose(LivingEntity actor, SkillCastPoseId pose, int durationTicks) {
        triggerPose(actor, pose, durationTicks, 0, false);
    }

    public static void triggerPose(LivingEntity actor, SkillCastPoseId pose, int durationTicks,
                                   float rollRadians, boolean mirrorHand) {
        SkillCastPoseRuntime.trigger(actor, pose, durationTicks, rollRadians, mirrorHand);
    }

    public static void setLoopPose(LivingEntity actor, SkillCastPoseId pose, boolean active) {
        setLoopPose(actor, pose, AbilityCastPresentation.class, active);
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
                                         SkillCastPoseId releasePose, int durationTicks) {
        releaseChargePose(actor, chargePose, source, releasePose, durationTicks, 0.0f, false);
    }

    public static void releaseChargePose(LivingEntity actor, SkillCastPoseId chargePose, Class<?> source,
                                         SkillCastPoseId releasePose, int durationTicks, float rollRadians,
                                         boolean mirrorHand) {
        SkillCastPoseRuntime.releaseFromCharge(actor, chargePose, source, releasePose, durationTicks,
                rollRadians, mirrorHand);
    }

    public static void clearPose(LivingEntity actor) {
        SkillCastPoseRuntime.clear(actor);
    }

    public static void clearPose(LivingEntity actor, SkillCastPoseId pose, Class<?> source) {
        setLoopPose(actor, pose, source, false);
    }
}

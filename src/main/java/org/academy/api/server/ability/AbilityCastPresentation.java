package org.academy.api.server.ability;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.server.ability.SkillCastPoseRuntime;

/** Presentation for authorized casts. Call from the logical server thread after the cast succeeds. */
public final class AbilityCastPresentation {
    private AbilityCastPresentation() {
    }

    /** Show authoritative charge on the caster's action bar, never rounding up before release is ready. */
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

    /** Plays a one-shot even when the clip's default is looping. */
    public static void triggerPose(LivingEntity actor, SkillCastPoseId pose, int durationTicks,
                                   float rollRadians, boolean mirrorHand) {
        SkillCastPoseRuntime.trigger(actor, pose, durationTicks, rollRadians, mirrorHand);
    }

    public static void setLoopPose(LivingEntity actor, SkillCastPoseId pose, boolean active) {
        setLoopPose(actor, pose, AbilityCastPresentation.class, active);
    }

    /** Uses a stable source key so skills sharing a clip can end independently. */
    public static void setLoopPose(LivingEntity actor, SkillCastPoseId pose, Class<?> source, boolean active) {
        SkillCastPoseRuntime.setLoop(actor, pose, source, active);
    }

    /** Starts a charging loop for this source with normalized progress. */
    public static void beginChargePose(LivingEntity actor, SkillCastPoseId pose, Class<?> source,
                                       float initialProgress) {
        SkillCastPoseRuntime.beginCharge(actor, pose, source, initialProgress);
    }

    /** Updates normalized progress, starting the charge if it is absent. */
    public static void updateChargePose(LivingEntity actor, SkillCastPoseId pose, Class<?> source, float progress) {
        SkillCastPoseRuntime.updateCharge(actor, pose, source, progress);
    }

    /** Ends the charging loop for this source. */
    public static void endChargePose(LivingEntity actor, SkillCastPoseId pose, Class<?> source) {
        SkillCastPoseRuntime.endCharge(actor, pose, source);
    }

    /** Replaces the charge with a one-shot, using no roll or hand mirroring. */
    public static void releaseChargePose(LivingEntity actor, SkillCastPoseId chargePose, Class<?> source,
                                         SkillCastPoseId releasePose, int durationTicks) {
        releaseChargePose(actor, chargePose, source, releasePose, durationTicks, 0.0f, false);
    }

    /** Replaces the charge with a one-shot in a single transition. */
    public static void releaseChargePose(LivingEntity actor, SkillCastPoseId chargePose, Class<?> source,
                                         SkillCastPoseId releasePose, int durationTicks, float rollRadians,
                                         boolean mirrorHand) {
        SkillCastPoseRuntime.releaseFromCharge(actor, chargePose, source, releasePose, durationTicks,
                rollRadians, mirrorHand);
    }

    /** Clears the actor's current pose and all active loops. */
    public static void clearPose(LivingEntity actor) {
        SkillCastPoseRuntime.clear(actor);
    }

    /** Ends one source's loop, preserving any other active sources. */
    public static void clearPose(LivingEntity actor, SkillCastPoseId pose, Class<?> source) {
        setLoopPose(actor, pose, source, false);
    }
}

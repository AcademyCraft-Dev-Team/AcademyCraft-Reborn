package org.academy.internal.common.ability.meltdowner.beam;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.network.SkillVfxState;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;
import org.jspecify.annotations.Nullable;

public final class ContinuousBeam {
    private static final float MAIN_HAND_VISUAL_OFFSET = 0.35f;

    private ContinuousBeam() {
    }

    public static HighSpeedElectronBeam spawn(ServerLevel level, ServerPlayer player,
                                              float scale, float initialLength) {
        return spawn(level, player, scale, initialLength, 0.0f);
    }

    public static HighSpeedElectronBeam spawnFromMainHand(ServerLevel level, ServerPlayer player,
                                                          float scale, float initialLength) {
        return spawn(level, player, scale, initialLength, mainHandVisualSideOffset(player));
    }

    private static HighSpeedElectronBeam spawn(ServerLevel level, ServerPlayer player,
                                               float scale, float initialLength, float visualSideOffset) {
        var beam = new HighSpeedElectronBeam(EntityTypes.HIGH_SPEED_ELECTRON_BEAM.get(), level);
        beam.shouldStopRay = false;
        beam.fired = true;
        beam.currentChargerTicks = HighSpeedElectronBeam.MAX_CHARGE_TICKS;
        beam.setContinuous(true);
        beam.setNoGravity(true);
        beam.setBeamScale(scale);
        beam.setVisualSideOffset(visualSideOffset);
        beam.setBeamLength(initialLength);
        follow(player, beam, initialLength);
        level.addFreshEntity(beam);
        return beam;
    }

    public static boolean follow(ServerPlayer player, HighSpeedElectronBeam beam, float length) {
        return follow(player, beam, length, new SkillVfxState.BeamAnchor(player.getUUID(), 0, 0.3f, 0, 0));
    }

    public static boolean followFromEye(ServerPlayer player, HighSpeedElectronBeam beam, float length) {
        return follow(player, beam, length, new SkillVfxState.BeamAnchor(player.getUUID(), 0, 0, 0, 0));
    }

    public static boolean followFromMainHand(ServerPlayer player, HighSpeedElectronBeam beam,
                                             float length, float forwardOffset) {
        var anchor = new SkillVfxState.BeamAnchor(player.getUUID(), Math.max(0, forwardOffset),
                0.3f, mainHandVisualSideOffset(player), length);
        if (!follow(player, beam, length, anchor)) return false;
        var origin = beam.position();
        var right = Vec3.directionFromRotation(0, player.getYRot()).cross(new Vec3(0, 1, 0));
        var muzzle = origin.add(right.scale(anchor.side()));
        var axis = origin.add(player.getLookAngle().scale(length)).subtract(muzzle);
        beam.setVisualSideOffset(0);
        beam.setPos(muzzle);
        beam.setYRot((float) Math.toDegrees(Math.atan2(-axis.x, axis.z)));
        beam.setXRot((float) Math.toDegrees(-Math.atan2(axis.y, axis.horizontalDistance())));
        beam.setBeamLength((float) axis.length());
        return true;
    }

    public static Vec3 mainHandOrigin(ServerPlayer player, float forwardOffset) {
        return player.getEyePosition().add(0.0, -0.3, 0.0)
                .add(player.getLookAngle().scale(Math.max(0.0f, forwardOffset)));
    }

    public static float mainHandVisualSideOffset(ServerPlayer player) {
        return player.getMainArm() == HumanoidArm.LEFT
                ? -MAIN_HAND_VISUAL_OFFSET
                : MAIN_HAND_VISUAL_OFFSET;
    }

    private static boolean follow(ServerPlayer player, @Nullable HighSpeedElectronBeam beam,
                                  float length, SkillVfxState.BeamAnchor anchor) {
        if (beam == null || beam.isRemoved() || beam.level() != player.level()) return false;
        if (beam.isContinuous()) beam.setVisualAnchor(anchor);
        beam.setPos(anchor.drop() == 0 ? player.getEyePosition() : mainHandOrigin(player, anchor.forward()));
        beam.setYRot(player.getYRot());
        beam.setXRot(player.getXRot());
        beam.setBeamLength(length);
        return true;
    }

    public static void kill(@Nullable HighSpeedElectronBeam beam) {
        if (beam != null && !beam.isRemoved()) beam.discard();
    }
}

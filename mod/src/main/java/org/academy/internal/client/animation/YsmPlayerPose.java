package org.academy.internal.client.animation;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.academy.api.client.render.state.AvatarRenderState;
import org.jspecify.annotations.Nullable;
import software.bernie.geckolib.animation.state.BoneSnapshot;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class YsmPlayerPose {
    private static final int STRIDE = 12;
    private static final int ROTATION_AND_POSITION = 6;
    private static final List<String> FLIGHT_PARENTS = List.of(
            "MAllBody", "AllBody", "DownBody", "UpperBody", "AllHead", "MHead", "Arm", "Leg",
            "LeftLowerLeg", "RightLowerLeg", "LeftFoot", "RightFoot"
    );
    private static final List<List<String>> LONG_HAIR_CHAINS = List.of(
            List.of("FLongHair", "MLongHair", "LongHair", "BackHair", "long_hair", "back_hair"),
            List.of("FLongLeftHair", "MLongLeftHair", "LongLeftHair"),
            List.of("FLongRightHair", "MLongRightHair", "LongRightHair")
    );
    private final int length;
    private final int[] longHairRoots;
    private final Map<String, Integer> offsets = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    public interface Bone {
        String academy$boneName();
    }

    public interface Model {
        YsmPlayerPose academy$playerPose();
    }

    public YsmPlayerPose(List<?> bones) {
        length = bones.size() * STRIDE;
        for (int i = 0; i < bones.size(); i++) {
            if (bones.get(i) instanceof Bone bone) offsets.putIfAbsent(bone.academy$boneName(), i * STRIDE);
        }
        if (!offsets.keySet().containsAll(YsmAnimations.BONES.values())) offsets.clear();
        longHairRoots = LONG_HAIR_CHAINS.stream()
                .flatMapToInt(chain -> chain.stream().filter(offsets::containsKey).limit(1).mapToInt(offsets::get))
                .toArray();
    }

    public static float[] apply(Object model, float[] pose) {
        if (!(model instanceof Model rig)) return pose;
        var state = EntityRenderContext.currentAvatar();
        if (state == null || !(state.entity instanceof AbstractClientPlayer player)) return pose;
        var flight = WingFlightAnimationClient.modelPose(state, player);
        var cast = SkillCastAnimationClient.overlay(state);
        if (flight == null && cast == null) return pose;
        return rig.academy$playerPose().compose(pose, state, flight, cast);
    }

    float[] compose(float[] pose, AvatarRenderState state, @Nullable Map<String, BoneSnapshot> flight,
                    SkillCastAnimationClient.@Nullable EvaluatedOverlay cast) {
        if (offsets.isEmpty() || pose.length != length) return pose;
        var frame = pose.clone();
        if (flight != null) fly(frame, state, flight);
        if (cast != null) applyCast(frame, state, cast);
        return frame;
    }

    private void fly(float[] frame, AvatarRenderState state, Map<String, BoneSnapshot> flight) {
        for (var name : FLIGHT_PARENTS) reset(frame, name);
        boolean right = !state.isUsingItem && !SkillCastAnimationClient.swinging(state, HumanoidArm.RIGHT);
        boolean left = !state.isUsingItem && !SkillCastAnimationClient.swinging(state, HumanoidArm.LEFT);
        if (right) reset(frame, "RightForeArm");
        if (left) reset(frame, "LeftForeArm");
        for (var entry : YsmAnimations.BONES.entrySet()) {
            var name = entry.getValue();
            if ((!right && name.equals("RightArm")) || (!left && name.equals("LeftArm"))) continue;
            int i = offsets.get(name);
            var sample = flight.get(entry.getKey());
            if (sample == null) {
                Arrays.fill(frame, i, i + ROTATION_AND_POSITION, 0);
                continue;
            }
            frame[i] = -sample.getRotX();
            frame[i + 1] = -sample.getRotY();
            frame[i + 2] = sample.getRotZ();
            frame[i + 3] = sample.getOffsetX();
            frame[i + 4] = sample.getOffsetY();
            frame[i + 5] = sample.getOffsetZ();
        }
        int head = offsets.get("Head");
        float flightPitch = frame[head];
        for (int root : longHairRoots) frame[root] -= flightPitch;
        var cape = offsets.get("Cape");
        if (cape != null) {
            float torsoPitch = -frame[offsets.get("Root")] - frame[offsets.get("UpBody")];
            frame[cape] = -GeckoPlayerModelAdapter.capePitch(-frame[cape], torsoPitch);
        }
        frame[head] -= state.xRot * Mth.DEG_TO_RAD;
        frame[head + 1] -= state.yRot * Mth.DEG_TO_RAD;
    }

    private void applyCast(float[] frame, AvatarRenderState state, SkillCastAnimationClient.EvaluatedOverlay cast) {
        var target = SkillCastAnimationClient.evaluate(cast);
        float weight = cast.cast().weight();
        rotate(frame, "UpBody", weight, target.torsoPitch, target.torsoYaw, target.torsoRoll);
        if (!SkillCastAnimationClient.swinging(state, HumanoidArm.RIGHT)) {
            float blend = target.rightArmWeight * weight;
            rotate(frame, "RightArm", blend, target.rightArmX, target.rightArmY, target.rightArmZ);
            rotate(frame, "RightForeArm", blend, -target.rightElbowBend, target.rightForearmTwist, 0);
        }
        if (!SkillCastAnimationClient.swinging(state, HumanoidArm.LEFT)) {
            float blend = target.leftArmWeight * weight;
            rotate(frame, "LeftArm", blend, target.leftArmX, target.leftArmY, target.leftArmZ);
            rotate(frame, "LeftForeArm", blend, -target.leftElbowBend, target.leftForearmTwist, 0);
        }
        if (!cast.airborneOrFlying() && target.legWeight > 0) {
            float blend = weight * target.legWeight * (1 - Mth.clamp(state.walkAnimationSpeed, 0, 1));
            rotate(frame, "RightLeg", blend, target.rightLegX, target.rightLegY, target.rightLegZ);
            rotate(frame, "LeftLeg", blend, target.leftLegX, target.leftLegY, target.leftLegZ);
            rotate(frame, "RightLowerLeg", blend, target.rightKneeBend, 0, 0);
            rotate(frame, "LeftLowerLeg", blend, target.leftKneeBend, 0, 0);
        }
    }

    private void reset(float[] frame, String name) {
        var i = offsets.get(name);
        if (i != null) Arrays.fill(frame, i, i + ROTATION_AND_POSITION, 0);
    }

    private void rotate(float[] frame, String name, float blend, float pitch, float yaw, float roll) {
        var i = offsets.get(name);
        if (i == null || blend <= 0) return;
        float weight = Math.min(blend, 1);
        frame[i] = Mth.lerp(weight, frame[i], -pitch);
        frame[i + 1] = Mth.lerp(weight, frame[i + 1], -yaw);
        frame[i + 2] = Mth.lerp(weight, frame[i + 2], roll);
    }
}

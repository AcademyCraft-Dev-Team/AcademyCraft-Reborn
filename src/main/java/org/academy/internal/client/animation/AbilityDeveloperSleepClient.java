package org.academy.internal.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.level.block.AbilityDeveloperSleep;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import static org.academy.AcademyCraft.academy;

public final class AbilityDeveloperSleepClient {
    public static final ContextKey<PodPose> CONTEXT_KEY =
            new ContextKey<>(academy("ability_developer_sleep_pose"));
    private static final double SLEEPING_HEIGHT = 0.6875;

    private AbilityDeveloperSleepClient() {
    }

    public static void extract(Avatar avatar, AvatarRenderState renderState) {
        var podPose = sample(avatar, renderState.partialTick);
        renderState.setRenderData(CONTEXT_KEY, podPose);
        if (podPose == null) return;

        renderState.pose = Pose.SLEEPING;
        renderState.bedOrientation = podPose.facing().getOpposite();
        renderState.walkAnimationPos = 0.0f;
        renderState.walkAnimationSpeed = 0.0f;
    }

    public static void applyModelTransform(AvatarRenderState renderState, PoseStack poseStack) {
        var podPose = renderState.getRenderData(CONTEXT_KEY);
        if (podPose == null) return;

        // LivingEntityRenderer has already translated from the bed head to the avatar's feet.
        var feet = new Vec3(renderState.x, renderState.y, renderState.z)
                .relative(podPose.facing(), renderState.eyeHeight - 0.1f);
        var offset = podPose.hinge().subtract(feet).scale(1.0 / renderState.scale);
        poseStack.translate(offset.x, offset.y, offset.z);
        poseStack.mulPose(rotation(podPose));
        poseStack.translate(-podPose.facing().getStepX() * 0.25, 0, -podPose.facing().getStepZ() * 0.25);
    }

    @Nullable
    public static CameraAdjustment cameraAdjustment(Camera camera, float partialTick) {
        if (!(camera.entity() instanceof LivingEntity livingEntity)) return null;
        var podPose = sample(livingEntity, partialTick);
        if (podPose == null) return null;

        var pivot = Vec3.upFromBottomCenterOf(podPose.sleepingPosition(), SLEEPING_HEIGHT)
                .relative(podPose.facing(), livingEntity.getEyeHeight(Pose.STANDING) - 0.1 + 0.25);
        var rotatedOffset = camera.position().subtract(pivot).toVector3f();
        rotation(podPose).transform(rotatedOffset);
        return new CameraAdjustment(
                podPose.hinge().add(rotatedOffset.x, rotatedOffset.y, rotatedOffset.z),
                podPose.angleDegrees()
        );
    }

    public static void stabilizeCamera(Camera camera, CameraRenderState renderState) {
        if (!(camera.entity() instanceof LivingEntity livingEntity)
                || !AbilityDeveloperSleep.isSleepingAtDeveloper(livingEntity)) {
            return;
        }

        renderState.entityRenderState.isSleeping = true;
        renderState.entityRenderState.backwardsInterpolatedWalkDistance = 0.0f;
        renderState.entityRenderState.bob = 0.0f;
    }

    @Nullable
    private static PodPose sample(LivingEntity sleeper, float partialTick) {
        if (!sleeper.isSleeping()) return null;
        var level = sleeper.level();
        if (level == null) return null;
        var sleepingPosition = sleeper.getSleepingPos().orElse(null);
        if (sleepingPosition == null) return null;

        var developer = AbilityDeveloperSleep.getDeveloperAt(level, sleepingPosition);
        if (developer == null) return null;
        var facing = developer.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        return new PodPose(
                developer.getBlockPos(),
                sleepingPosition,
                facing,
                developer.getPodRotationDegrees(partialTick),
                Math.min(1, developer.getPodStandingTime(partialTick) / 0.2083f)
        );
    }

    private static Quaternionf rotation(PodPose podPose) {
        Direction axis = podPose.facing().getCounterClockWise();
        return new Quaternionf().rotationAxis(
                podPose.angleDegrees() * ((float) Math.PI / 180.0f),
                axis.getStepX(),
                0.0f,
                axis.getStepZ()
        );
    }

    public record PodPose(
            BlockPos mainPosition,
            BlockPos sleepingPosition,
            Direction facing,
            float angleDegrees,
            float lift
    ) {
        // AbilityDeveloperModel's "up" bone: 16 - 20.9 + 1.9 pixels, plus the standing keyframes.
        Vec3 hinge() {
            return Vec3.upFromBottomCenterOf(mainPosition, 0.5 + lift / 16.0)
                    .relative(facing, (3.0 - 2.0 * angleDegrees / 60.0) / 16.0);
        }
    }

    public record CameraAdjustment(Vec3 position, float pitchOffset) {
    }
}

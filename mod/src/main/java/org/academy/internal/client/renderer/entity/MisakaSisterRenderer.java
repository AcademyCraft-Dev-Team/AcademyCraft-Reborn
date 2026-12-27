package org.academy.internal.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.jspecify.annotations.Nullable;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class MisakaSisterRenderer extends GeoEntityRenderer<MisakaSisterEntity> {
    private static final float CARRY_WHOLE_PITCH = 0.45f;

    private static final float ALL_PIVOT_Y = 26.8f;

    private static final float INCAP_WHOLE_ROLL = (float) (Math.PI * 0.5);

    private static final float INCAP_GROUND_DROP_Y = -(ALL_PIVOT_Y - 3.5f);

    public MisakaSisterRenderer(EntityRendererProvider.Context context) {
        super(context, new SisterModel());
        withScale(MisakaSisterEntity.MODEL_RENDER_SCALE);
        this.shadowRadius = 0.4f * MisakaSisterEntity.MODEL_RENDER_SCALE;
    }

    @Override
    protected void applyRotations(MisakaSisterEntity entity, PoseStack pose, float age, float yaw, float tick, float scale) {
        if (entity.isIncapacitated() || entity.isAlive() && !entity.isSleeping() && entity.deathTime > 0) {
            pose.mulPose(Axis.YP.rotationDegrees(180F - yaw));
        } else {
            super.applyRotations(entity, pose, age, yaw, tick, scale);
        }
    }

    private static final class SisterModel extends DefaultedEntityGeoModel<MisakaSisterEntity> {
        private SisterModel() {
            super(AcademyCraft.academy("misaka_sister"), "Head");
        }

        @Override
        public void setCustomAnimations(MisakaSisterEntity entity, long instanceId, AnimationState<MisakaSisterEntity> state) {
            super.setCustomAnimations(entity, instanceId, state);
            getBone("All").ifPresent(root -> root.setPosY(0));
            if (entity.isPassenger() && entity.getVehicle() instanceof Player) {
                applyCarriedPose(this);
            } else if (entity.isIncapacitated()) {
                applyIncapacitatedPose(this);
            }
        }
    }

    public record Motion(@Nullable String clip, double seconds, boolean incapacitated) {
        public static Motion capture(MisakaSisterEntity entity, float age) {

            if (entity.isIncapacitated()) return new Motion(null, 0, true);
            String clip = !entity.onGround() ? "jump" : entity.walkAnimation.speed() >= 0.015F ? "walk" : "idle";
            return new Motion(clip, age / 20.0, false);
        }

        double secondsAt(Motion next, float phase, double length) {
            if (clip == null || !clip.equals(next.clip)) return (phase < 0.5F ? seconds : next.seconds) % length;
            double start = seconds % length;
            double end = next.seconds % length;
            return Mth.lerp((double) phase, start, end < start ? end + length : end) % length;
        }
    }

    private static void applyCarriedPose(SisterModel snapshots) {
        setRot(snapshots, "All", CARRY_WHOLE_PITCH, 0.0f, 0.0f);
        setRot(snapshots, "TopBody", -0.35f, 0.0f, -0.08f);
        setRot(snapshots, "LeftArm", 0.95f, 0.0f, -0.45f);
        setRot(snapshots, "RightArm", 0.90f, 0.0f, 0.50f);
        setRot(snapshots, "LeftLeg", 0.85f, 0.0f, -0.15f);
        setRot(snapshots, "RightLeg", 0.90f, 0.0f, 0.12f);
        setRot(snapshots, "LeftLowerLeg", 0.45f, 0.0f, 0.0f);
        setRot(snapshots, "RightLowerLeg", 0.48f, 0.0f, 0.0f);
    }

    private static void applyIncapacitatedPose(SisterModel snapshots) {

        snapshots.getBone("All").ifPresent(snapshot -> {
            snapshot.setPosY(INCAP_GROUND_DROP_Y);
            snapshot.setRotX(0.08f);
            snapshot.setRotY(0F);
            snapshot.setRotZ(INCAP_WHOLE_ROLL);
        });
        setRot(snapshots, "TopBody", 0.20f, 0.0f, 0.05f);
        setRot(snapshots, "Head", 0.40f, 0.20f, 0.0f);
        setRot(snapshots, "LeftArm", 0.70f, 0.0f, -0.45f);
        setRot(snapshots, "RightArm", 0.15f, 0.0f, 0.55f);
        setRot(snapshots, "LeftLeg", 0.25f, 0.0f, -0.12f);
        setRot(snapshots, "RightLeg", 0.55f, 0.0f, 0.18f);
        setRot(snapshots, "LeftLowerLeg", 0.35f, 0.0f, 0.0f);
        setRot(snapshots, "RightLowerLeg", 0.70f, 0.0f, 0.0f);
    }

    private static void setRot(SisterModel snapshots, String bone, float x, float y, float z) {
        snapshots.getBone(bone).ifPresent(part -> {
            part.setRotX(x);
            part.setRotY(y);
            part.setRotZ(z);
        });
    }

}

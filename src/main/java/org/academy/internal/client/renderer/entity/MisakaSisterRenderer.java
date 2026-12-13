package org.academy.internal.client.renderer.entity;

import com.geckolib.animation.object.LoopType;
import com.geckolib.animation.state.AnimationPoint;
import com.geckolib.animation.state.ControllerState;
import com.geckolib.cache.GeckoLibResources;
import com.geckolib.constant.DataTickets;
import com.geckolib.constant.DefaultAnimations;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import it.unimi.dsi.fastutil.objects.Reference2DoubleMaps;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.jspecify.annotations.Nullable;

/**
 * GeckoLib renderer for Misaka Sister. When she is carried (passenger of a player),
 * Movement animations stop and a static hug silhouette is applied to geo bones.
 * Incapacitated sisters use a light slumped pose (not vanilla death flip).
 */
public final class MisakaSisterRenderer extends GeoEntityRenderer<MisakaSisterEntity, LivingEntityRenderState> {
    private static final Identifier ANIMATIONS = AcademyCraft.academy("entity/misaka_sister");
    private static final DataTicket<Boolean> CARRIED = DataTicket.create("academy_misaka_carried", Boolean.class);
    private static final DataTicket<Boolean> INCAPACITATED = DataTicket.create("academy_misaka_incap", Boolean.class);

    /**
     * Whole-pose pitch on root {@code All} while carried (GeckoLib radians).
     * Tips the cradle as one rigid pose (head + body + legs) so feet rise without
     * changing inter-joint fold angles.
     */
    private static final float CARRY_WHOLE_PITCH = 0.45f;

    /**
     * {@code All} pivot Y in geo units (see misaka_sister.geo.json). Rolling around this
     * mid-torso pivot lifts the body unless we also drop the bone onto the ground.
     */
    private static final float ALL_PIVOT_Y = 26.8f;
    /** ~90° onto the side — readable as downed without vanilla death flip. */
    private static final float INCAP_WHOLE_ROLL = (float) (Math.PI * 0.5);
    /**
     * Drop so the side rests on the ground (pivot height minus ~half torso thickness).
     * GeckoLib applies {@code translateY / 16} as blocks.
     */
    private static final float INCAP_GROUND_DROP_Y = -(ALL_PIVOT_Y - 3.5f);

    public MisakaSisterRenderer(EntityRendererProvider.Context context) {
        super(context, EntityTypes.MISAKA_SISTER.get());
        withScale(MisakaSisterEntity.MODEL_RENDER_SCALE);
        this.shadowRadius = 0.4f * MisakaSisterEntity.MODEL_RENDER_SCALE;
    }

    @Override
    public void extractRenderState(MisakaSisterEntity entity, LivingEntityRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        // deathTime / orphaned SLEEPING pose apply a 90° Z flip in GeoEntityRenderer.applyRotations.
        // GeckoLib also caches ENTITY_POSE during fillRenderState — patching state.pose alone is not enough.
        if (entity.isAlive()) {
            state.deathTime = 0.0f;
            if (state.pose == Pose.DYING || (state.pose == Pose.SLEEPING && !entity.isSleeping())) {
                clearSleepFlip(state);
            }
        }
        if (entity.isIncapacitated()) {
            state.deathTime = 0.0f;
            if (state.pose == Pose.DYING || state.pose == Pose.SLEEPING) {
                clearSleepFlip(state);
            }
        }
    }

    private static void clearSleepFlip(LivingEntityRenderState state) {
        state.pose = Pose.STANDING;
        state.bedOrientation = null;
        asGeo(state).addGeckolibData(DataTickets.ENTITY_POSE, Pose.STANDING);
    }

    @Override
    public void addRenderData(
            MisakaSisterEntity animatable,
            @Nullable Void relatedObject,
            LivingEntityRenderState renderState,
            float partialTick
    ) {
        boolean carried = animatable.isPassenger() && animatable.getVehicle() instanceof Player;
        asGeo(renderState).addGeckolibData(CARRIED, carried);
        asGeo(renderState).addGeckolibData(INCAPACITATED, !carried && animatable.isIncapacitated());
    }

    /** Store the Movement clip and cursor, not GeckoLib's mutable keyframe indices or render state. */
    public record Motion(@Nullable String clip, double seconds, boolean incapacitated) {
        public static Motion capture(MisakaSisterEntity entity, float age) {
            // Offscreen actors have no extracted controller. Match the Movement selector until rendered.
            if (entity.isIncapacitated()) return new Motion(null, 0, true);
            String clip = !entity.onGround() ? "jump" : entity.walkAnimation.speed() >= 0.015F ? "walk" : "idle";
            return new Motion(clip, age / 20.0, false);
        }

        public static Motion capture(LivingEntityRenderState state) {
            var geo = asGeo(state);
            boolean down = Boolean.TRUE.equals(geo.getGeckolibData(INCAPACITATED));
            var controllers = geo.getGeckolibData(DataTickets.ANIMATION_CONTROLLER_STATES);
            if (down || controllers == null || controllers.length == 0) return new Motion(null, 0, down);
            var point = controllers[0].animationPoint();
            return new Motion(point.animation().name(), point.animTime(), false);
        }

        public void apply(LivingEntityRenderState state, Motion next, float phase) {
            var chosen = phase < 0.5F ? this : next;
            var geo = asGeo(state);
            geo.addGeckolibData(INCAPACITATED, chosen.incapacitated);
            geo.addGeckolibData(DataTickets.ENTITY_POSE, state.pose);
            geo.addGeckolibData(DataTickets.PACKED_OVERLAY, OverlayTexture.pack(0.0F, state.hasRedOverlay));
            var animations = GeckoLibResources.getBakedAnimations().cache().get(ANIMATIONS);
            var animation = animations == null || chosen.clip == null ? null : animations.getAnimation(chosen.clip);
            if (animation == null || animation.length() <= 0) {
                geo.addGeckolibData(DataTickets.ANIMATION_CONTROLLER_STATES, new ControllerState[0]);
                return;
            }
            double time = secondsAt(next, phase, animation.length());
            var point = AnimationPoint.createFor(animation, null, LoopType.LOOP, time);
            var controller = new ControllerState(point, null, -1.0, 0, false, null, geo, Reference2DoubleMaps.emptyMap());
            geo.addGeckolibData(DataTickets.ANIMATION_CONTROLLER_STATES, new ControllerState[]{controller});
        }

        double secondsAt(Motion next, float phase, double length) {
            if (clip == null || !clip.equals(next.clip)) return (phase < 0.5F ? seconds : next.seconds) % length;
            double start = seconds % length;
            double end = next.seconds % length;
            return Mth.lerp((double) phase, start, end < start ? end + length : end) % length;
        }
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void adjustModelBonesForRender(RenderPassInfo renderPassInfo, BoneSnapshots snapshots) {
        GeoRenderState geoState = (GeoRenderState) renderPassInfo.renderState();
        if (Boolean.TRUE.equals(geoState.getOrDefaultGeckolibData(CARRIED, false))) {
            applyCarriedPose(snapshots);
            return;
        }
        if (Boolean.TRUE.equals(geoState.getOrDefaultGeckolibData(INCAPACITATED, false))) {
            applyIncapacitatedPose(snapshots);
            return;
        }
        DefaultAnimations.hardcodedHeadRotation(renderPassInfo, snapshots, "Head");
    }

    /**
     * Hug silhouette: relative limb folds stay fixed; {@code All} applies the whole-pose tip.
     */
    private static void applyCarriedPose(BoneSnapshots snapshots) {
        setRot(snapshots, "All", CARRY_WHOLE_PITCH, 0.0f, 0.0f);
        setRot(snapshots, "TopBody", -0.35f, 0.0f, -0.08f);
        setRot(snapshots, "LeftArm", 0.95f, 0.0f, -0.45f);
        setRot(snapshots, "RightArm", 0.90f, 0.0f, 0.50f);
        setRot(snapshots, "LeftLeg", 0.85f, 0.0f, -0.15f);
        setRot(snapshots, "RightLeg", 0.90f, 0.0f, 0.12f);
        setRot(snapshots, "LeftLowerLeg", 0.45f, 0.0f, 0.0f);
        setRot(snapshots, "RightLowerLeg", 0.48f, 0.0f, 0.0f);
    }

    private static void applyIncapacitatedPose(BoneSnapshots snapshots) {
        // Drop first (matrix order), then roll around the lowered pivot so she lies on the ground.
        snapshots.ifPresent("All", snapshot -> {
            snapshot.setTranslation(0.0f, INCAP_GROUND_DROP_Y, 0.0f);
            snapshot.setRotation(0.08f, 0.0f, INCAP_WHOLE_ROLL);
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

    private static void setRot(BoneSnapshots snapshots, String bone, float x, float y, float z) {
        snapshots.ifPresent(bone, snapshot -> snapshot.setRotation(x, y, z));
    }

    private static GeoRenderState asGeo(LivingEntityRenderState state) {
        return (GeoRenderState) (Object) state;
    }
}

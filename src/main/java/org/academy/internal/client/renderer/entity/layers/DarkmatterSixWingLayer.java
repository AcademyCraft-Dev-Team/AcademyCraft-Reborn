package org.academy.internal.client.renderer.entity.layers;

import com.geckolib.cache.GeckoLibResources;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.constant.dataticket.DataTicket;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.academy.AcademyCraft;
import org.academy.api.client.render.AvatarBackPose;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.internal.client.animation.SixWingMotion;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.academy.internal.client.animation.WingFlightAnimationTimeline;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.ability.darkmatter.skills.lv5.SixWingFlightState;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

@EventBusSubscriber(Dist.CLIENT)
public final class DarkmatterSixWingLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    private static final Identifier MODEL = AcademyCraft.academy("entity/darkmatter_six_wings");
    private static final Identifier ATLAS = AcademyCraft.academy("textures/entity/darkmatter_six_wings.png");
    private static final DataTicket<WingSample> FRAME = DataTicket.create("academy:six_wing_frame", WingSample.class);
    private static final WingSample HIDDEN = new WingSample(null);
    private static final Map<Avatar, SixWingMotion> MOTIONS = new WeakHashMap<>();
    private static @Nullable BakedGeoModel baked;
    private static @Nullable SixWingMesh mesh;

    private record WingSample(SixWingMotion.@Nullable Frame frame) {}

    public DarkmatterSixWingLayer(RenderLayerParent<AvatarRenderState, PlayerModel> renderer) {
        super(renderer);
    }

    public static SixWingMotion.@Nullable Frame sample(Avatar actor, WingFlightAnimationTimeline.Playback playback) {
        boolean enabled = actor.isAlive() && actor.getData(AttachmentTypes.DARKMATTER_SIX_WINGS.get());
        var motion = MOTIONS.get(actor);
        if (!enabled && motion == null) return null;
        double now = TemporalPresentationClock.sampleEntityTicks(actor);
        if (motion == null) {
            motion = new SixWingMotion(now);
            MOTIONS.put(actor, motion);
        }
        var mode = actor.getData(AttachmentTypes.SIX_WING_FLIGHT.get());
        var frame = motion.sample(now, enabled, mode,
                mode == SixWingFlightState.GROUND && actor.onGround() && groundUnderLowerWings(actor), playback);
        if (!enabled && frame.opening() <= 0) MOTIONS.remove(actor);
        return frame.opening() > 0 ? frame : null;
    }

    public static void apply(Avatar actor, AvatarRenderState state, SixWingMotion.@Nullable Frame frame) {
        var client = Minecraft.getInstance();
        boolean insideActor = client.getCameraEntity() == actor && client.options.getCameraType().isFirstPerson();
        state.addGeckolibData(FRAME, insideActor || frame == null ? HIDDEN : new WingSample(frame));
    }

    private static boolean groundUnderLowerWings(Avatar actor) {
        double yaw = Math.toRadians(actor.yBodyRot);
        double x = Math.cos(yaw);
        double z = Math.sin(yaw);
        for (float distance : LOWER_WING_PROBES) {
            var pos = BlockPos.containing(actor.getX() + distance*x, actor.getY() - .2,
                    actor.getZ() + distance*z);
            if (!actor.level().getBlockState(pos).getCollisionShape(actor.level(), pos).isEmpty()) return true;
        }
        return false;
    }

    private static final float[] LOWER_WING_PROBES = {-2.75f, -1.75f, 1.75f, 2.75f};

    public static void strike(Avatar actor) {
        var motion = MOTIONS.get(actor);
        if (motion != null) motion.strike(TemporalPresentationClock.sampleEntityTicks(actor));
    }

    @Override
    public void submit(PoseStack poses, SubmitNodeCollector collector, int light, AvatarRenderState state, float yaw, float pitch) {
        var sample = state.getGeckolibData(FRAME);
        if (sample == null || sample.frame() == null || state.isInvisible) return;
        var body = HumanoidSurfacePose.get(state.id);
        if (body == null) return;
        AvatarBackPose.markWingsSubmitted(state.id);
        poses.pushPose();
        poses.mulPose(body[HumanoidSurfacePose.BODY]);
        draw(poses, collector, light, sample.frame());
        poses.popPose();
    }

    @SubscribeEvent
    public static void renderMissingLayers(LevelRenderEvent event) {
        for (var avatar : AvatarBackPose.entries()) {
            if (avatar.wingsSubmitted()) continue;
            var state = avatar.state();
            var sample = state.getGeckolibData(FRAME);
            var frame = sample == null ? sampleMissing(state, event.getPartialTick()) : sample.frame();
            if (frame == null) continue;
            var poses = new PoseStack();
            poses.mulPose(avatar.torso());
            draw(poses, event.getSubmitNodeCollector(), state.lightCoords, frame);
            AvatarBackPose.markWingsSubmitted(state.id);
        }
    }

    private static SixWingMotion.@Nullable Frame sampleMissing(AvatarRenderState state, float partialTick) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(state.id) instanceof Avatar actor)) return null;
        if (!MOTIONS.containsKey(actor) && !actor.getData(AttachmentTypes.DARKMATTER_SIX_WINGS.get())) return null;
        return sample(actor, WingFlightAnimationClient.sample(actor, partialTick));
    }

    private static void draw(PoseStack poses, SubmitNodeCollector collector, int light, SixWingMotion.Frame frame) {
        var model = GeckoLibResources.getBakedModels().cache().get(MODEL);
        if (model == null) return;
        if (baked != model || mesh == null) {
            mesh = new SixWingMesh(model);
            baked = model;
        }
        poses.translate(0, 4f/16, 2.5f/16);
        poses.scale(-1, -1, 1);
        poses.translate(0, -6f/16, 0);
        var geometry = mesh;
        int color = Math.round(frame.opening()*255)<<24 | 0xffffff;
        collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(ATLAS), (pose, buffer) ->
                geometry.render(frame, pose, buffer, light, color));
    }
}

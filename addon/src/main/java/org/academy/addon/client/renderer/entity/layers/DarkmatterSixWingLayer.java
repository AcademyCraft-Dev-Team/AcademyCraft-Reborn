package org.academy.addon.client.renderer.entity.layers;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.academy.AcademyCraft;
import org.academy.addon.client.animation.SixWingMotion;
import org.academy.addon.common.darkmatter.skills.lv5.SixWingFlightState;
import org.academy.addon.registry.AddonAttachmentTypes;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.academy.api.client.render.AvatarBackPose;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.jspecify.annotations.Nullable;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;

import java.util.Map;
import java.util.WeakHashMap;

import static org.academy.AcademyPresentation.PRESENTATION;

@EventBusSubscriber(Dist.CLIENT)
public final class DarkmatterSixWingLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final ResourceLocation MODEL = AcademyCraft.academy("geo/entity/darkmatter_six_wings.geo.json");
    private static final ResourceLocation ATLAS = AcademyCraft.academy("textures/entity/darkmatter_six_wings.png");
    private static final Map<Player, SixWingMotion> MOTIONS = new WeakHashMap<>();
    private static @Nullable BakedGeoModel baked;
    private static @Nullable SixWingMesh mesh;

    public DarkmatterSixWingLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> renderer) {
        super(renderer);
    }

    public static SixWingMotion.@Nullable Frame sample(Player actor, WingFlightAnimationTimeline.Playback playback) {
        boolean enabled = actor.isAlive() && actor.getData(AddonAttachmentTypes.DARKMATTER_SIX_WINGS.get());
        var motion = MOTIONS.get(actor);
        if (!enabled && motion == null) return null;
        double now = PRESENTATION.sampleEntityTicks(actor);
        if (motion == null) {
            motion = new SixWingMotion(now);
            MOTIONS.put(actor, motion);
        }
        var mode = actor.getData(AddonAttachmentTypes.SIX_WING_FLIGHT.get());
        var frame = motion.sample(now, enabled, mode,
                mode == SixWingFlightState.GROUND && actor.onGround() && groundUnderLowerWings(actor), playback);
        if (!enabled && frame.opening() <= 0) MOTIONS.remove(actor);
        return frame.opening() > 0 ? frame : null;
    }

    private static boolean groundUnderLowerWings(Player actor) {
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

    public static void strike(Player actor) {
        var motion = MOTIONS.get(actor);
        if (motion != null) motion.strike(PRESENTATION.sampleEntityTicks(actor));
    }

    @Override
    public void render(PoseStack poses, MultiBufferSource buffers, int light, AbstractClientPlayer actor,
                       float walkPosition, float walkSpeed, float partialTick, float ageInTicks, float yaw, float pitch) {
        var client = Minecraft.getInstance();
        if (actor.isInvisible() || client.getCameraEntity() == actor && client.options.getCameraType().isFirstPerson()) return;
        AvatarBackPose.markWingsSubmitted(actor.getId());
        var playback = PRESENTATION.playback(actor.getId());
        if (playback == null) playback = PRESENTATION.sample(actor, partialTick);
        var frame = sample(actor, playback);
        if (frame == null) return;
        poses.pushPose();
        HumanoidSurfacePose.applyChestPose(getParentModel().body, poses);
        draw(poses, buffers, light, frame);
        poses.popPose();
    }

    @SubscribeEvent
    public static void renderMissingLayers(LevelRenderEvent event) {
        for (var avatar : AvatarBackPose.entries()) {
            if (avatar.wingsSubmitted() || !(avatar.state().entity instanceof AbstractClientPlayer actor)) continue;
            if (!MOTIONS.containsKey(actor) && !actor.getData(AddonAttachmentTypes.DARKMATTER_SIX_WINGS.get())) continue;
            var playback = PRESENTATION.playback(actor.getId());
            if (playback == null) playback = PRESENTATION.sample(actor, event.getPartialTick());
            var frame = sample(actor, playback);
            if (frame == null) continue;
            var poses = new PoseStack();
            poses.mulPose(avatar.torso());
            draw(poses, event.submitNodeCollector().buffers(), avatar.state().lightCoords, frame);
            AvatarBackPose.markWingsSubmitted(actor.getId());
        }
    }

    private static void draw(PoseStack poses, MultiBufferSource buffers, int light, SixWingMotion.Frame frame) {
        var model = GeckoLibCache.getBakedModels().get(MODEL);
        if (model == null) return;
        if (baked != model || mesh == null) {
            mesh = new SixWingMesh(model);
            baked = model;
        }
        poses.translate(0, 4f/16, 2.5f/16);
        poses.scale(-1, -1, 1);
        poses.translate(0, -6f/16, 0);
        int color = Math.round(frame.opening()*255)<<24 | 0xffffff;
        mesh.render(frame, poses.last(), buffers.getBuffer(RenderType.entityTranslucent(ATLAS)), light, color);
    }
}

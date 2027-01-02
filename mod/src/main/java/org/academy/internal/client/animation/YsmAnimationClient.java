package org.academy.internal.client.animation;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import org.academy.api.client.animation.WingFlightAnimationTimeline.Phase;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.WingPose;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.academy.internal.common.world.effect.StatusEffects;
import org.jspecify.annotations.Nullable;
import software.bernie.geckolib.event.GeoRenderEvent;

import java.util.IdentityHashMap;
import java.util.Map;

@EventBusSubscriber(Dist.CLIENT)
public final class YsmAnimationClient {
    private static final boolean ENABLED = ModList.get().isLoaded("yes_steve_model");
    private static final boolean COMBINED_RENDERERS = ENABLED && ModList.get().isLoaded("dragonminez");
    private static final int HELD_MODEL_REFRESH_TICKS = 3;
    static final int MIRRORED = 64;
    static final int HOVER = Phase.values().length;
    private static @Nullable LocalPlayer checkedPlayer;
    private static int lastModelTick;
    private static boolean modelActive;
    private static volatile Map<AbstractClientPlayer, Pose> poses = Map.of();

    private YsmAnimationClient() {}

    public static boolean combinedRenderers() {
        return COMBINED_RENDERERS;
    }

    public static void recordPlayerModel(AbstractClientPlayer player, boolean handled) {
        if (COMBINED_RENDERERS && player instanceof LocalPlayer local && local == Minecraft.getInstance().player) {
            checkedPlayer = local;
            lastModelTick = local.tickCount;
            modelActive = handled;
        }
    }

    public static void refreshHeldModel(LocalPlayer player, int light) {
        if (player == checkedPlayer && player.tickCount - lastModelTick < HELD_MODEL_REFRESH_TICKS) return;
        try (var scratch = new ByteBufferBuilder(4096)) {
            boolean handled = ClientHooks.renderSpecificFirstPersonArm(new PoseStack(),
                    type -> new BufferBuilder(scratch, type.mode(), type.format()), light, player, player.getMainArm());
            recordPlayerModel(player, handled);
        }
    }

    public static boolean rendersHands(LocalPlayer player) {
        return modelActive && player == checkedPlayer && Minecraft.getInstance().options.getCameraType().isFirstPerson();
    }

    @SubscribeEvent
    public static void onPlayerBody(GeoRenderEvent.Entity.Pre event) {
        if (COMBINED_RENDERERS && event.getEntity() instanceof LocalPlayer player && rendersHands(player)
                && EntityRenderContext.current(player) == null && Minecraft.getInstance().getCameraEntity() == player) {
            event.setCanceled(true);
        }
    }

    public static void tick() {
        if (!ENABLED) return;
        if (checkedPlayer != Minecraft.getInstance().player) checkedPlayer = null;
        var level = Minecraft.getInstance().level;
        if (level == null) {
            poses = Map.of();
            return;
        }
        var next = new IdentityHashMap<AbstractClientPlayer, Pose>();
        for (var player : level.players()) {
            var cast = castLevel(player);
            var flight = flightLevel(player);
            if (cast != 0 || flight != 0) next.put(player, new Pose(cast, flight));
        }
        poses = next;
    }

    private static int castLevel(AbstractClientPlayer player) {
        var cast = SkillCastAnimationClient.sampleFirstPerson(player);
        if (cast == null || cast.pose() == SkillCastPoseId.NONE
                || MisakaCarryClient.shouldApplyCarryArmPose(player.getId())) {
            return 0;
        }
        boolean mirrored = cast.mirrorHand() ^ (player.getMainArm() == HumanoidArm.LEFT);
        return cast.pose().ordinal() + (mirrored ? MIRRORED : 0);
    }

    private static int flightLevel(AbstractClientPlayer player) {
        var playback = WingFlightAnimationClient.playback(player.getId());
        if (TemporalAnimationHistory.playing(player)) return playback == null ? 0 : playback.phase().ordinal();
        if (playback != null || WingFlightAnimationClient.requestedPose(player) != WingPose.IDLE) {
            playback = WingFlightAnimationClient.sample(player, 1.0F);
            if (playback.phase() != Phase.IDLE) return playback.phase().ordinal();
        }
        return WingFlightAnimationClient.hovering(player) ? HOVER : 0;
    }

    public static @Nullable MobEffectInstance sample(AbstractClientPlayer player, Holder<MobEffect> signal) {
        var pose = poses.get(player);
        if (pose == null) return null;
        int level = signal.is(StatusEffects.CAST_ANIMATION.getKey()) ? pose.cast : pose.flight;
        return level == 0 ? null : new MobEffectInstance(signal, 1, level - 1, false, false, false);
    }

    private record Pose(int cast, int flight) {}
}

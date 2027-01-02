package org.academy.internal.client.animation;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import org.academy.AcademyCraftClient;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.render.state.AvatarRenderState;
import org.academy.api.client.render.state.EntityRenderState;
import org.academy.api.client.render.state.HumanoidRenderState;
import org.academy.api.client.render.state.LivingEntityRenderState;
import org.academy.internal.client.ability.aeromanip.HighSpeedJetHighlightClient;
import org.academy.internal.client.time.ProtectedView;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.jspecify.annotations.Nullable;

public final class EntityRenderContext implements AutoCloseable {
    private static final ThreadLocal<@Nullable EntityRenderContext> CURRENT = new ThreadLocal<>();

    private final @Nullable EntityRenderContext previous;
    private final boolean inventoryPreview;
    public final EntityRenderState state;

    public EntityRenderContext(Entity entity, float partialTick, int light) {
        this(worldState(entity, partialTick, light), false);
    }

    private EntityRenderContext(EntityRenderState state, boolean inventoryPreview) {
        this.state = state;
        this.inventoryPreview = inventoryPreview;
        previous = CURRENT.get();
        CURRENT.set(this);
    }

    public static EntityRenderContext hudPreview(LivingEntity entity, float partialTick, int light) {
        var state = extract(entity, partialTick, light);
        state.outlineColor = 0;
        return new EntityRenderContext(state, true);
    }

    public static EntityRenderContext inventoryPreview(LivingEntity entity) {
        var body = entity.yBodyRot;
        var head = entity.yHeadRot;
        var pitch = entity.getXRot();
        var state = (LivingEntityRenderState) extract(entity, 1.0F, LightTexture.FULL_BRIGHT);
        applyInventoryPose(state, body, head, pitch);
        return new EntityRenderContext(state, true);
    }

    static void applyInventoryPose(LivingEntityRenderState state, float body, float head, float pitch) {
        state.outlineColor = 0;
        state.bodyRot = body;
        state.yRot = Mth.wrapDegrees(head - body);
        state.xRot = state.pose == Pose.FALL_FLYING ? 0.0F : pitch;
    }

    private static EntityRenderState worldState(Entity entity, float partialTick, int light) {
        var local = entity instanceof LocalPlayer player && TemporalClientRuntime.protectsLocalRender(player)
                ? player : null;
        var frame = local == null ? partialTick : ProtectedView.playerFrame(local);
        var phase = TemporalEntityPresentation.samplePhase(entity, frame);
        var state = extract(entity, phase, light);
        if (local != null && state instanceof LivingEntityRenderState body) ProtectedView.restore(local, body, phase);
        TemporalEntityPresentation.applyRenderState(entity, state, frame);
        return state;
    }

    private static EntityRenderState extract(Entity entity, float phase, int light) {
        var state = entity instanceof AbstractClientPlayer ? new AvatarRenderState()
                : entity instanceof LivingEntity ? new HumanoidRenderState() : new EntityRenderState();
        state.extract(entity, phase);
        state.lightCoords = light;
        if (entity instanceof LivingEntity living && state instanceof LivingEntityRenderState body) {
            AcademyCraftClient.extractRenderState(living, body);
        }
        return state;
    }

    static @Nullable AvatarRenderState currentAvatar() {
        var context = CURRENT.get();
        return context != null && context.state instanceof AvatarRenderState avatar ? avatar : null;
    }

    public static @Nullable EntityRenderState current(Entity entity) {
        var context = CURRENT.get();
        return context != null && context.state.entity == entity ? context.state : null;
    }

    public static boolean isInventoryPreview(Entity entity) {
        var context = CURRENT.get();
        return context != null && context.inventoryPreview && context.state.entity == entity;
    }

    public static @Nullable Integer outlineColor(Entity entity) {
        if (!entity.level().isClientSide()) return null;
        if (entity instanceof LivingEntity living) {
            var color = ClientAddonHooks.entityOutlineColor(living);
            if (color != null) return color;
        }
        if (HighSpeedJetHighlightClient.shouldHighlightEntity(entity)) {
            return HighSpeedJetHighlightClient.WHITE_OUTLINE;
        }
        return null;
    }

    @Override
    public void close() {
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }
}

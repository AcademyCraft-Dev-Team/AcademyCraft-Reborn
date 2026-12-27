package org.academy.internal.client.animation;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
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
    private static final ThreadLocal<@Nullable EntityRenderState> CURRENT = new ThreadLocal<>();

    private final @Nullable EntityRenderState previous;
    public final EntityRenderState state;

    public EntityRenderContext(Entity entity, float partialTick, int light) {
        previous = CURRENT.get();
        var local = entity instanceof LocalPlayer player && TemporalClientRuntime.protectsLocalRender(player)
                ? player : null;
        var frame = local == null ? partialTick : ProtectedView.playerFrame(local);
        var phase = TemporalEntityPresentation.samplePhase(entity, frame);
        state = entity instanceof AbstractClientPlayer ? new AvatarRenderState()
                : entity instanceof LivingEntity ? new HumanoidRenderState() : new EntityRenderState();
        state.extract(entity, phase);
        state.lightCoords = light;
        state.x = Mth.lerp(phase, entity.xOld, entity.getX());
        state.y = Mth.lerp(phase, entity.yOld, entity.getY());
        state.z = Mth.lerp(phase, entity.zOld, entity.getZ());
        if (entity instanceof LivingEntity living && state instanceof LivingEntityRenderState body) {
            AcademyCraftClient.extractRenderState(living, body);
            if (local != null) ProtectedView.restore(local, body, phase);
        }
        TemporalEntityPresentation.applyRenderState(entity, state, frame);
        CURRENT.set(state);
    }

    public static @Nullable EntityRenderState current(Entity entity) {
        var state = CURRENT.get();
        return state != null && state.entity == entity ? state : null;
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

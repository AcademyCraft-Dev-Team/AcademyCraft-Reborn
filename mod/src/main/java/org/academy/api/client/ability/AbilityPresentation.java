package org.academy.api.client.ability;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.academy.api.common.ability.Skill;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

public interface AbilityPresentation {
    void registerToggle(Skill skill, String id, String labelKey, String option);

    WingFlightAnimationTimeline.Playback sample(Player avatar, float partialTick);

    WingFlightAnimationTimeline.@Nullable Playback playback(int entityId);

    float samplePhase(Entity entity, float frame);

    Vec3 samplePosition(Entity entity, float frame);

    Vec3 samplePosition(Entity entity, float frame, float phase);

    double sampleAge(Entity entity, float frame);

    double sampleEntityTicks(@Nullable Entity entity);

    record Slash(Vec3 position, float xRot, float yRot, float scale, int direction, int lifetimeTicks) {}

    void registerSlash(Consumer<Slash> listener);

    @Nullable Matrix4f wingTransform(int id);

    float[] limbRings();
}

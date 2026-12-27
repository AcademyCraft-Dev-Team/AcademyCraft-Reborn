package org.academy.api.client.render.state;

import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.world.entity.AnimationState;
import org.joml.Vector3f;

public record KeyframeAnimation(HierarchicalModel<?> model, AnimationDefinition definition) {
    public void apply(AnimationState state, float age) {
        state.updateTime(age, 1F);
        state.ifStarted(running -> apply(running.getAccumulatedTime(), 1F));
    }

    public void apply(long millis, float weight) {
        KeyframeAnimations.animate(model, definition, millis, weight, new Vector3f());
    }
}

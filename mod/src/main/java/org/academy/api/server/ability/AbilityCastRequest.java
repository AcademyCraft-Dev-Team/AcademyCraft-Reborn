package org.academy.api.server.ability;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

public record AbilityCastRequest(ResourceLocation skill, @Nullable LivingEntity target, @Nullable ServerPlayer controller) {
    public AbilityCastRequest {
        if (skill == null) throw new IllegalArgumentException("skill");
    }
    public static AbilityCastRequest autonomous(ResourceLocation skill, @Nullable LivingEntity target) {
        return new AbilityCastRequest(skill, target, null);
    }
}

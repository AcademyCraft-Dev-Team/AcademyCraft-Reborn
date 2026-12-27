package org.academy.api.server.ability.program;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import java.util.List;

public record ProgramActionContext(ServerPlayer caster, ResourceLocation category, Skill skill, int nodeId,
                                   List<LivingEntity> targets) {
    public ProgramActionContext {
        targets = List.copyOf(targets);
    }
}

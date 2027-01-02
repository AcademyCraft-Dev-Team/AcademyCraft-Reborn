package org.academy.api.common.ability.program;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.academy.api.server.ability.program.ProgramActionContext;

import java.util.List;

public interface ProgramAction {
    ResourceKey<Skill> requiredSkill();

    float cpCost();

    default List<LivingEntity> targets() {
        return List.of();
    }

    default void validate(ProgramActionContext context) throws Exception {
    }

    ProgramEffect apply(ProgramActionContext context) throws Exception;
}

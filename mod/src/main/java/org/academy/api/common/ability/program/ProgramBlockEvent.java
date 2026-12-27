package org.academy.api.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public interface ProgramBlockEvent {
    ResourceLocation dimension();
    BlockPos position();
    int range();
    Enum<?> trigger();
    @Nullable UUID actor();
    @Nullable UUID hit();
    @Nullable UUID endpoint();
    boolean contains(Entity entity);
}

package org.academy.mixin.common;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Set;

@Mixin(ServerLevel.class)
public interface ExecutionServerLevelAccess {
    @Accessor("navigatingMobs") Set<Mob> academy$executionNavigatingMobs();
}

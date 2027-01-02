package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import java.util.ArrayList;

final class SubLevelDetachedContents {
    private SubLevelDetachedContents() {
    }

    static void dropIfMassless(SubLevelRuntime runtime, SubLevel subLevel, ServerPlayer actor) {
        var storage = runtime.storage();
        var level = storage.level();
        var bounds = subLevel.localBounds();
        var remaining = new ArrayList<BlockPos>();
        for (var local : BlockPos.betweenClosed(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(Math.nextDown(bounds.maxX), Math.nextDown(bounds.maxY),
                        Math.nextDown(bounds.maxZ)))) {
            var position = storage.worldPosition(subLevel.plot(), local);
            var state = level.getBlockState(position);
            if (state.isAir()) continue;
            if (!state.getCollisionShape(level, position).isEmpty()) return;
            remaining.add(local.immutable());
        }
        for (var local : remaining) {
            var position = storage.worldPosition(subLevel.plot(), local);
            var state = level.getBlockState(position);
            if (state.isAir()) continue;
            if (!state.getCollisionShape(level, position).isEmpty()) return;
            var hostPosition = BlockPos.containing(subLevel.pose().localToWorldPoint(Vec3.atCenterOf(local)));
            var host = runtime.host();
            if (actor.serverLevel() != host || !actor.isAlive() || actor.isRemoved()) return;
            if (!host.mayInteract(actor, hostPosition)
                    || !SubLevelMiningRules.canMine(actor, level, position, state, level.getBlockEntity(position)))
                continue;
            if (CommonHooks.fireBlockBreak(level, actor.gameMode.getGameModeForPlayer(), actor, position, state).isCanceled())
                continue;
            if (actor.serverLevel() != host || !actor.isAlive() || actor.isRemoved()) return;
            if (level.getBlockState(position) != state || !host.mayInteract(actor, hostPosition)
                    || !SubLevelMiningRules.canMine(actor, level, position, state, level.getBlockEntity(position)))
                continue;
            level.destroyBlock(position, !actor.getAbilities().instabuild, actor);
        }
    }
}

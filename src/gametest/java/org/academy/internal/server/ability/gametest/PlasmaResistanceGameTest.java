package org.academy.internal.server.ability.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;

import java.util.Objects;
import java.util.function.Consumer;

final class PlasmaResistanceGameTest {
    private PlasmaResistanceGameTest() {}

    static void verify(GameTestHelper helper, ServerPlayer player) {
        var level = player.level();
        var low = helper.absolutePos(new BlockPos(4, 15, 4));
        var high = low.east(18);
        var guarded = high.east(18);
        var block = org.academy.internal.common.world.level.block.Blocks.DARKMATTER_BLOCK.get().defaultBlockState();
        for (var base : new BlockPos[]{low, high, guarded}) {
            level.getChunkAt(base);
            level.setBlockAndUpdate(front(base), base.equals(guarded) ? Blocks.STONE.defaultBlockState() : block);
            level.setBlockAndUpdate(behind(base), Blocks.STONE.defaultBlockState());
            if (level.getBlockEntity(front(base)) instanceof DarkmatterBlockEntity material) {
                material.initialize(new DarkmatterBlockProfile(17, base.equals(low) ? .5f : 1200, false), player.getUUID());
            }
        }
        helper.assertTrue(level.getBlockState(front(low)) == level.getBlockState(front(high))
                        && level.getBlockState(front(low)).getExplosionResistance(level, front(low), null) == .5f
                        && level.getBlockState(front(high)).getExplosionResistance(level, front(high), null) == 1200,
                "The two positions must have the same block state and different live resistances");
        int[] canceled = {0};
        var protectedPos = front(guarded);
        Consumer<BreakBlockEvent> guard = event -> {
            if (event.getLevel() == level && event.getPos().equals(protectedPos)) {
                canceled[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(guard);
        try {
            for (var base : new BlockPos[]{low, high, guarded}) {
                detonate(helper, player, base, 7.5f);
            }
            var invalid = guarded.east(18);
            level.setBlockAndUpdate(front(invalid), Blocks.STONE.defaultBlockState());
            detonate(helper, player, invalid, Float.POSITIVE_INFINITY);
            helper.assertTrue(level.getBlockState(front(invalid)).is(Blocks.STONE), "An invalid blast must not change terrain");
        } finally {
            NeoForge.EVENT_BUS.unregister(guard);
        }
        helper.assertTrue(level.getBlockState(front(low)).isAir() && level.getBlockState(behind(low)).isAir(),
                "The weak material and the ordinary stone behind it must break");
        helper.assertTrue(level.getBlockState(front(high)).equals(block) && level.getBlockState(behind(high)).is(Blocks.STONE),
                "The strong material must survive and shield the stone behind it");
        helper.assertTrue(canceled[0] > 0 && level.getBlockState(protectedPos).is(Blocks.STONE)
                        && level.getBlockState(behind(guarded)).is(Blocks.STONE),
                "Protection must receive the break event and shield the stone behind it");
        AcademyCraft.LOGGER.info("PLASMA_RESISTANCE_PASS power=7.5 hardness=17 low=0.5 destroyed=true rear_destroyed=true"
                + " high=1200 survived=true rear_survived=true protected_breaks_canceled={}", canceled[0]);
    }

    // The first of the skill's 24 rays passes through both cells in this direction.
    private static BlockPos front(BlockPos base) { return base.offset(1, 3, 0); }
    private static BlockPos behind(BlockPos base) { return base.offset(2, 6, 0); }

    private static void detonate(GameTestHelper helper, ServerPlayer player, BlockPos base, float power) {
        var level = player.level();
        var center = Vec3.atCenterOf(base);
        var plasma = Objects.requireNonNull(EntityTypes.PLASMA.get().create(level, EntitySpawnReason.COMMAND));
        plasma.snapTo(center);
        plasma.launch(player.getUUID(), center, 2.5, 0, 0, power, true, 0);
        helper.assertTrue(level.addFreshEntity(plasma), "The live plasma projectile must spawn");
        for (int tick = 0; tick < 7 && !plasma.isRemoved(); tick++) plasma.tick();
        helper.assertTrue(plasma.isRemoved(), "The projectile must complete its impact");
    }
}

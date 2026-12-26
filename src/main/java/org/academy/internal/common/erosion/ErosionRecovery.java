package org.academy.internal.common.erosion;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ErosionRecovery {
    private record Repair(long time, long pos) {}
    private static final Comparator<Repair> ORDER = Comparator.comparingLong(Repair::time).thenComparingLong(Repair::pos);
    private static final Map<ServerLevel, NavigableSet<Repair>> QUEUES = new WeakHashMap<>();

    private record Expiry(long time, WeakReference<ErosionFragment> fragment) {}
    private static final Map<ServerLevel, ArrayDeque<Expiry>> FRAGMENTS = new WeakHashMap<>();

    private ErosionRecovery() {}

    static void trackFragment(ServerLevel level, ErosionFragment fragment) {
        var queue = FRAGMENTS.computeIfAbsent(level, ignored -> new ArrayDeque<>());
        queue.addLast(new Expiry(level.getGameTime() + ErosionFragment.LIFETIME_TICKS, new WeakReference<>(fragment)));
    }

    private static void expireFragments(ServerLevel level) {
        var queue = FRAGMENTS.get(level);
        if (queue == null) return;
        while (!queue.isEmpty() && queue.getFirst().time <= level.getGameTime()) {
            var fragment = queue.removeFirst().fragment.get();
            if (fragment != null && !fragment.isRemoved() && fragment.level() == level) fragment.discard();
        }
        if (queue.isEmpty()) FRAGMENTS.remove(level);
    }

    static void track(ServerLevel level, long pos, ErodedBlocks.@Nullable Cell old, ErodedBlocks.@Nullable Cell next) {
        if (old != null && next != null && old.repairAt() == next.repairAt()) return;
        if (old != null) {
            var queue = QUEUES.get(level);
            if (queue != null) queue.remove(new Repair(old.repairAt(), pos));
        }
        if (next != null) QUEUES.computeIfAbsent(level, ignored -> new TreeSet<>(ORDER)).add(new Repair(next.repairAt(), pos));
    }

    @SubscribeEvent public static void loaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var data = chunk.getExistingDataOrNull(AttachmentTypes.ERODED_CELLS.get());
        if (data == null) return;
        HashMap<Long, ErodedBlocks.Cell> migrated = null;
        for (var entry : data.cells().entrySet()) {
            var cell = entry.getValue().dated(level.getGameTime());
            track(level, entry.getKey(), null, cell);
            if (cell != entry.getValue()) {
                if (migrated == null) migrated = new HashMap<>(data.cells());
                migrated.put(entry.getKey(), cell);
            }
        }
        if (migrated != null) {
            chunk.setData(AttachmentTypes.ERODED_CELLS, new ErodedBlocks.ChunkData(Map.copyOf(migrated), data.lastChange()));
            chunk.markUnsaved();
        }
    }

    @SubscribeEvent public static void unloaded(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var data = chunk.getExistingDataOrNull(AttachmentTypes.ERODED_CELLS.get());
        if (data != null) data.cells().forEach((pos, cell) -> track(level, pos, cell, null));
    }

    @SubscribeEvent public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        expireFragments(level);
        var queue = QUEUES.get(level);
        long now = level.getGameTime();
        for (int budget = 64; budget > 0 && queue != null && !queue.isEmpty() && queue.first().time <= now; budget--) {
            var repair = queue.removeFirst();
            var pos = BlockPos.of(repair.pos);
            var cell = ErodedBlocks.at(level, pos);
            if (cell == null || cell.repairAt() > now) continue;
            var restored = BeamErosion.original(cell.state()).shape().move(pos);
            boolean occupied = level.getEntitiesOfClass(net.minecraft.world.entity.player.Player.class,
                    restored.bounds(), player -> !player.isSpectator() && player.isAlive()).stream().anyMatch(player ->
                    net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(restored,
                            net.minecraft.world.phys.shapes.Shapes.create(player.getBoundingBox().deflate(1e-7)),
                            net.minecraft.world.phys.shapes.BooleanOp.AND));
            if (occupied) queue.add(new Repair(now + 20, repair.pos));
            else ErodedBlocks.put(level, pos, null);
        }
    }

    @SubscribeEvent public static void healed(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity living) || !(living.level() instanceof ServerLevel)
                || !living.isAlive() || living.getHealth() < living.getMaxHealth()) return;
        if (living.hasData(AttachmentTypes.ZOMBIE_EROSION)) living.removeData(AttachmentTypes.ZOMBIE_EROSION);
        if (living.hasData(AttachmentTypes.LIVING_EROSION)) living.removeData(AttachmentTypes.LIVING_EROSION);
    }
}

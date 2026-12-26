package org.academy.internal.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilityBlockDrops;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.common.ability.accelerator.program.AcceleratorBlockDisplacementRuntime;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.authority.CallerAuthority;
import org.jspecify.annotations.Nullable;

import java.util.*;

/** Sparse, server-thread journal. Each frame describes the transition ending at that tick. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TemporalBlockHistory implements AutoCloseable {
    private static final int MAX_FRAME = 1024;
    private static final int MAX_CHANGES = 16_384;
    private static final int MAX_DISPLAY_BYTES = 4 * 1024 * 1024;
    private static final int MAX_DROPS = 512;
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final ThreadLocal<Map<ServerLevel, List<TemporalBlockHistory>>> ACTIVE = new ThreadLocal<>();

    private final ServerLevel level;
    private final TemporalScope scope;
    private final NavigableMap<Long, List<Change>> frames = new TreeMap<>();
    private final Map<BlockPos, Change> pending = new LinkedHashMap<>();
    private final Set<Change> withDrops = new HashSet<>();
    private final Set<BlockPos> watched = new HashSet<>();
    private final Set<BlockPos> blocked = new HashSet<>();
    private boolean locked;
    private boolean restoring;
    private boolean overflow;
    private int retained;
    private int displayBytes;
    private int dropCount;
    private int pendingDrops;
    private int skipped;

    TemporalBlockHistory(ServerLevel level, TemporalScope scope) {
        if (!(scope instanceof TemporalScope.Sphere) && !(scope instanceof TemporalScope.Dimension)) {
            throw new IllegalArgumentException("Block history requires a sphere or a dimension");
        }
        this.level = level;
        this.scope = scope;
        if (ACTIVE.get() == null) ACTIVE.set(new IdentityHashMap<>());
        ACTIVE.get().computeIfAbsent(level, ignored -> new ArrayList<>()).add(this);
    }

    private static @Nullable List<TemporalBlockHistory> active(ServerLevel level) {
        var map = ACTIVE.get();
        return map == null ? null : map.get(level);
    }

    // The runtime admits only disjoint regions, so a cell has at most one journal.
    private static @Nullable TemporalBlockHistory at(@Nullable List<TemporalBlockHistory> histories, BlockPos pos) {
        if (histories == null) return null;
        for (int i = 0; i < histories.size(); i++) {
            var history = histories.get(i);
            if (history.restoring || history.overflow) continue;
            if (history.scope instanceof TemporalScope.Sphere sphere
                    && sphere.center().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                    > sphere.radius() * sphere.radius()) continue;
            return history;
        }
        return null;
    }

    public static void changed(ServerLevel level, BlockPos pos, BlockState before, BlockState after, int flags) {
        var history = at(active(level), pos);
        if (history == null || history.locked && !history.watched.contains(pos)) return;
        if (!CallerAuthority.after(TemporalBlockHistory.class, "changed").isAcademy()) return;
        if (history.locked) {
            history.blocked.add(pos.immutable());
            return;
        }
        var change = history.edit(pos);
        if (change == null) return;
        if (change.rejected) {
            change.last = after;
            return;
        }
        try {
            if (change.last == null) change.before = TemporalBlockImage.capture(level, pos, before);
            else if (change.last != before) change.rejected = true;
            change.last = after;
            change.abilityHarvest |= !before.isAir() && AbilityBlockDrops.currentBreaker() != null;
            change.rejected |= change.before == null || !TemporalBlockImage.supported(after)
                    || (flags & (Block.UPDATE_MOVE_BY_PISTON | Block.UPDATE_SKIP_ON_PLACE)) != 0
                    || level.restoringBlockSnapshots || !before.is(after.getBlock()) && transferring();
        } catch (RuntimeException failure) {
            // Never let a failed sample interrupt LevelChunk between section and heightmap writes.
            change.rejected = true;
            change.last = after;
        }
    }

    // These operations move the physical block without creating a BlockDropsEvent. Either
    // endpoint may be outside the sphere, so neither is an independent reversible edit.
    private static boolean transferring() {
        return WALKER.walk(frames -> frames.limit(20).anyMatch(frame -> {
            var type = frame.getDeclaringClass().getNestHost();
            return type == FallingBlockEntity.class || type == ServerTeleportProgramRuntime.class
                    || type == AcceleratorBlockDisplacementRuntime.class;
        }));
    }

    private @Nullable Change edit(BlockPos pos) {
        if (locked) return null;
        var existing = pending.get(pos);
        if (existing != null) return existing;
        if (pending.size() >= MAX_FRAME) {
            overflow = true;
            return null;
        }
        var change = new Change(pos.immutable());
        pending.put(change.pos, change);
        return change;
    }

    // NeoForge can fire this either before destroyBlock or after playerDestroy removes the cell.
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void drops(BlockDropsEvent event) {
        var history = at(active(event.getLevel()), event.getPos());
        if (history == null) return;
        var change = history.edit(event.getPos());
        if (change == null || change.rejected) return;
        var items = event.getDrops();
        if (event.isCanceled() || event.getDroppedExperience() != 0 || change.dropState != null
                || items.isEmpty() || items.size() > 16) {
            change.rejected = true;
            return;
        }
        history.pendingDrops += items.size();
        if (history.pendingDrops > MAX_DROPS) {
            history.overflow = true;
            return;
        }
        change.dropState = event.getState();
        change.drops = items.stream().map(Drop::new).toList();
    }

    // Explosions can merge loot from many cells into a single stack, even across the boundary.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void exploded(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var histories = active(level);
        if (histories == null) return;
        for (var pos : event.getAffectedBlocks()) {
            var history = at(histories, pos);
            if (history == null) continue;
            var change = history.edit(pos);
            if (change != null) change.rejected = true;
        }
    }

    void sample(long tick, long firstTick) {
        while (!frames.isEmpty() && frames.firstKey() <= firstTick) {
            frames.pollFirstEntry().getValue().forEach(this::forget);
        }
        if (overflow) throw new IllegalStateException("Block timeline exceeded its per-tick budget");
        if (tick > firstTick) {
            for (var change : pending.values()) retain(tick, change);
        }
        pending.clear();
        pendingDrops = 0;
        validate();
    }

    private void retain(long tick, Change change) {
        var last = change.last;
        if (last == null) return;
        var before = change.before;
        if (before == null || change.abilityHarvest && change.dropState == null
                || change.dropState != null && (change.dropState != before.state() || !last.isAir())) {
            change.rejected = true;
        } else if (!change.rejected) {
            var after = TemporalBlockImage.current(level, change.pos);
            if (after == null || after.state() != last) change.rejected = true;
            else if (before.equals(after) && change.drops.isEmpty()) return;
            else change.replay = new Replay(before, after);
        }
        if (change.rejected) {
            change.before = null;
            change.replay = null;
            change.drops = List.of();
        }
        var frame = frames.computeIfAbsent(tick, ignored -> new ArrayList<>());
        frame.add(change);
        if (!change.drops.isEmpty()) withDrops.add(change);
        retained++;
        displayBytes += change.bytes();
        dropCount += change.drops.size();
        if (retained > MAX_CHANGES || displayBytes > MAX_DISPLAY_BYTES || dropCount > MAX_DROPS
                || frame.size() > MAX_FRAME) {
            overflow = true;
            throw new IllegalStateException("Block timeline exceeded its history budget");
        }
    }

    private void forget(Change change) {
        retained--;
        displayBytes -= change.bytes();
        dropCount -= change.drops.size();
        withDrops.remove(change);
    }

    void lock(long tick, long firstTick) {
        if (locked) return;
        sample(tick, firstTick);
        locked = true;
        for (var frame : frames.values()) for (var change : frame) watched.add(change.pos);
    }

    void rewind(long from, long to) {
        restoring = true;
        try {
            for (long t = from; t > to; t--) {
                var frame = frames.remove(t);
                if (frame == null) continue;
                for (var change : frame.reversed()) {
                    if (blocked.contains(change.pos) || !restore(change)) {
                        blocked.add(change.pos);
                        skipped++;
                    }
                    forget(change);
                }
            }
        } finally {
            restoring = false;
        }
    }

    void validate() {
        if (withDrops.isEmpty()) return;
        var live = withDrops.iterator();
        while (live.hasNext()) {
            var change = live.next();
            for (var drop : change.drops) {
                if (drop.find(level, scope) == null) {
                    change.rejected = true;
                    live.remove();
                    break;
                }
            }
        }
    }

    private boolean restore(Change change) {
        var replay = change.replay;
        if (change.rejected || replay == null || !level.getWorldBorder().isWithinBounds(change.pos)
                || !replay.after.matches(level, change.pos)) return false;
        if (change.drops.isEmpty()) return replay.before.restore(level, change.pos);
        var items = new ArrayList<ItemEntity>(change.drops.size());
        for (var drop : change.drops) {
            var item = drop.find(level, scope);
            if (item == null) return false;
            items.add(item);
        }
        boolean committed = false;
        try {
            if (!replay.before.restore(level, change.pos)) return false;
            // A synchronous block callback may have moved, consumed, or changed the original drops.
            for (int i = 0; i < items.size(); i++) {
                if (change.drops.get(i).find(level, scope) != items.get(i)) return false;
            }
            for (var item : items) {
                item.discard();
                if (!item.isRemoved()) return false;
            }
            committed = true;
            return true;
        } finally {
            if (!committed && replay.before.matches(level, change.pos) && !replay.after.restore(level, change.pos)) {
                throw new IllegalStateException("Cannot retract rejected block replay at " + change.pos);
            }
        }
    }

    void branch(long tick) {
        // A conflict invalidates the older chain, not new edits after resume.
        for (var frame : frames.entrySet()) {
            frame.getValue().removeIf(change -> {
                if (frame.getKey() <= tick && !blocked.contains(change.pos)) return false;
                forget(change);
                return true;
            });
        }
        frames.values().removeIf(List::isEmpty);
        watched.clear();
        blocked.clear();
        locked = false;
    }

    int skipped() { return skipped; }

    @Override
    public void close() {
        var map = ACTIVE.get();
        var histories = map == null ? null : map.get(level);
        if (histories != null && histories.remove(this) && histories.isEmpty()) {
            map.remove(level);
            if (map.isEmpty()) ACTIVE.remove();
        }
        frames.clear();
        pending.clear();
        withDrops.clear();
        watched.clear();
        blocked.clear();
    }

    private record Replay(TemporalBlockImage before, TemporalBlockImage after) {}

    private static final class Change {
        final BlockPos pos;
        @Nullable TemporalBlockImage before;
        @Nullable Replay replay;
        @Nullable BlockState last;
        @Nullable BlockState dropState;
        List<Drop> drops = List.of();
        boolean abilityHarvest;
        boolean rejected;

        Change(BlockPos pos) { this.pos = pos; }

        int bytes() {
            return replay == null ? 0 : replay.before.bytes() + replay.after.bytes();
        }
    }

    private record Drop(UUID uuid, int id, ItemStack stack) {
        Drop(ItemEntity entity) { this(entity.getUUID(), entity.getId(), entity.getItem().copy()); }

        @Nullable ItemEntity find(ServerLevel level, TemporalScope scope) {
            if (!(level.getEntity(uuid) instanceof ItemEntity entity) || entity.getId() != id || !entity.isAlive()
                    || entity.isPassenger() || entity.isVehicle() || !scope.contains(level.dimension(), entity.position())
                    || stack.isEmpty() || !ItemStack.matches(stack, entity.getItem())) return null;
            var service = (TemporalRuntime) TemporalApi.get(level.getServer());
            if (service.hasSingleTimeline(uuid)) return null;
            var source = TemporalPauseSource.ACADEMY_PAUSE;
            return service.isImmune(entity, source) || service.isRateImmune(entity, source) ? null : entity;
        }
    }
}

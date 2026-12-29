package org.academy.internal.common.ability.accelerator.space;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.Displacement;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.ProjectileMove;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.Translation;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.TranslationReason;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.internal.common.ability.teleport.effect.TeleportCompletedEvent;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class VectorSpaceRuntime {
    private static final Map<LivingEntity, List<Watch<LivingEntity>>> WATCHES = new IdentityHashMap<>();
    private static final Map<BlockKey, List<Watch<BlockKey>>> BLOCKS = new HashMap<>();
    private static final Map<LivingEntity, ArrayDeque<Sample>> SAMPLES = new IdentityHashMap<>();
    private static final Set<LivingEntity> COPYING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final int SAMPLE_TICKS = 160;

    private VectorSpaceRuntime() {}

    private record Sample(Displacement displacement, ServerLevel level, int tick) {}
    private record BlockKey(ServerLevel level, BlockPos cell, Block block) {}

    private static final class Watch<K> implements AutoCloseable {
        final Map<K, List<Watch<K>>> registry;
        final LivingEntity observer;
        final K subject;
        final Consumer<Displacement> listener;
        boolean closed;

        Watch(Map<K, List<Watch<K>>> registry, LivingEntity observer, K subject, Consumer<Displacement> listener) {
            this.registry = registry;
            this.observer = observer;
            this.subject = subject;
            this.listener = listener;
            registry.computeIfAbsent(subject, _ -> new ArrayList<>()).add(this);
        }

        void deliver(ServerLevel level, Displacement displacement) {
            if (closed || !live(observer, level)) return;
            var origin = subject instanceof BlockKey ? observer.getEyePosition() : observer.position();
            if (observer != subject && origin.distanceToSqr(displacement.from()) > 24 * 24) return;
            var samples = SAMPLES.computeIfAbsent(observer, _ -> new ArrayDeque<>());
            if (samples.size() >= 16) samples.removeFirst();
            samples.addLast(new Sample(displacement, level, level.getServer().getTickCount()));
            try {
                listener.accept(displacement);
            } catch (RuntimeException failure) {
                close();
                AcademyCraft.LOGGER.warn("Closing failed displacement listener for {}", observer.getUUID(), failure);
            }
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            var watches = registry.get(subject);
            if (watches != null && watches.remove(this) && watches.isEmpty()) registry.remove(subject);
        }
    }

    public static AutoCloseable watch(LivingEntity observer, LivingEntity subject, Consumer<Displacement> listener) {
        var level = requireLevel(observer);
        if (listener == null || !live(subject, level) || subject.distanceToSqr(observer) > 24 * 24) {
            throw new IllegalArgumentException("Invalid displacement observation");
        }
        return new Watch<>(WATCHES, observer, subject, listener);
    }

    public static AutoCloseable watchBlock(LivingEntity observer, BlockPos source, Consumer<Displacement> listener) {
        var level = requireLevel(observer);
        if (listener == null || blockObscured(observer, level, source))
            throw new IllegalArgumentException("Invalid block observation");
        var key = new BlockKey(level, source.immutable(), level.getBlockState(source).getBlock());
        return new Watch<>(BLOCKS, observer, key, listener);
    }

    private static boolean blockObscured(LivingEntity observer, ServerLevel level, BlockPos source) {
        var center = Vec3.atCenterOf(source);
        var eye = observer.getEyePosition();
        if (eye.distanceToSqr(center) > 24 * 24 || !level.isInWorldBounds(source)
                || !level.getWorldBorder().isWithinBounds(source) || !hasChunkAt(level, source)
                || StructureBackendRouter.privateBlockPosition(level, source)
                || level.getBlockState(source).isAir()) return true;
        var hit = WorldBlockTargets.clip(observer, eye, center, ClipContext.Block.OUTLINE);
        return hit.hit() && !Objects.equals(source, hit.terrainBlock());
    }

    /** Copy transfers never feed another observer, including another player's watch. */
    public static void blockTransferred(LivingEntity actor, ServerLevel level, BlockPos from, BlockPos to, Block block) {
        if (!BLOCKS.isEmpty() && !COPYING.contains(actor)) pendingBlockTransfer(level, from, to, block).run();
    }

    /** Snapshot observers at movement time, but deliver only once the calling transaction is final. */
    public static Runnable pendingBlockTransfer(ServerLevel level, BlockPos from, BlockPos to, Block block) {
        var watches = BLOCKS.get(new BlockKey(level, from, block));
        if (watches == null || from.equals(to)) return () -> {};
        var pending = List.copyOf(watches);
        var start = Vec3.atCenterOf(from);
        var end = Vec3.atCenterOf(to);
        return () -> {
            for (var watch : pending) watch.deliver(level, new Displacement(start, end, "block", null));
        };
    }

    /** Called only after the native operation succeeded, never from a cancellable pre-event. */
    public static void completed(Entity subject, Level sourceLevel, Vec3 from, String source, @Nullable UUID pearl) {
        if (!(sourceLevel instanceof ServerLevel level) || !(subject instanceof LivingEntity living)
                || WATCHES.isEmpty() || COPYING.contains(living)) return;
        var watches = WATCHES.get(living);
        if (watches == null || !live(living, level)) return;
        var to = living.position();
        if (!Double.isFinite(from.distanceToSqr(to)) || from.distanceToSqr(to) < 1.0e-8) return;
        for (var watch : List.copyOf(watches)) {
            watch.deliver(level, new Displacement(from, to, source, pearl));
        }
    }

    @SubscribeEvent
    public static void onTeleport(TeleportCompletedEvent event) {
        if (event.sourceLevel() != event.destinationLevel()) return;
        // TeleportSync supplies bounding-box centers. Convert both ends to feet coordinates.
        var subject = event.entity();
        var from = subject.position().add(event.origin().subtract(event.destination()));
        completed(subject, event.sourceLevel(), from, "academy", null);
    }

    public static Translation translation(AbilityActorContext actor, LivingEntity target, Vec3 offset,
                                          Predicate<Vec3> allowed, boolean execute) {
        return direct(actor, target, execute, () -> VectorTranslation.entity(actor, target, offset, allowed, execute));
    }

    public static Translation translation(AbilityActorContext actor, BlockPos source, Vec3 offset,
                                          Predicate<Vec3> allowed, boolean execute) {
        return direct(actor, actor.subject(), execute, () -> VectorTranslation.block(actor, source, offset, allowed, execute));
    }

    private static Translation direct(AbilityActorContext actor, LivingEntity subject, boolean execute,
                                      Supplier<Translation> operation) {
        var level = actor.level();
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Server thread required");
        var binding = PrecisionTarget.current(actor.subject());
        if (!live(actor.subject(), level) || !live(subject, binding == null || subject == actor.subject() ? level : binding.level())
                || binding != null && binding.entity() != null && binding.entity() != subject) {
            return new Translation(TranslationReason.INVALID_TARGET, Vec3.ZERO);
        }
        if (COPYING.contains(subject)) return new Translation(TranslationReason.BLOCKED, Vec3.ZERO);
        if (!execute) return operation.get();
        // TeleportCompletedEvent uses the moved entity. Block transfers report the caster instead.
        COPYING.add(subject);
        try {
            return operation.get();
        } finally {
            COPYING.remove(subject);
        }
    }

    public static boolean copy(AbilityActorContext actor, Displacement displacement) {
        var level = requireActor(actor);
        var subject = actor.subject();
        return consume(level, subject, displacement, () -> {
            if (EntityMotionGuard.wouldBlockTeleportFrom(subject, subject)) return false;
            var offset = displacement.offset();
            var bounds = subject.getBoundingBox().move(offset);
            if (!loaded(level, bounds) || !level.noCollision(subject, bounds)) return false;
            var start = new EntitySpatialTransfers.Address(level.dimension(), subject.position());
            var end = new EntitySpatialTransfers.Address(level.dimension(), subject.position().add(offset));
            var target = new EntitySpatialTransfers.Target(subject.getUUID(), start);
            var admission = new EntitySpatialTransfers.Admission(e -> e == subject && loaded(level, bounds),
                    true, true, true, true, true);
            return EntitySpatialTransfers.transfer(subject, target, end, admission).transferred();
        });
    }

    public static boolean copyBlock(AbilityActorContext actor, Displacement displacement, BlockPos source,
                                    Predicate<BlockPos> allowed) {
        var level = requireActor(actor);
        var subject = actor.subject();
        return consume(level, subject, displacement, () -> {
            var offset = displacement.blockOffset();
            if (offset.equals(BlockPos.ZERO) || blockObscured(subject, level, source)
                    || !(subject instanceof ServerPlayer) && !EventHooks.canEntityGrief(level, subject)) return false;
            BiPredicate<ServerLevel, BlockPos> permission = (world, cell) ->
                    world == level && live(subject, level) && level.areEntitiesLoaded(ChunkPos.pack(cell))
                            && allowed.test(cell) && editable(subject, level, cell);
            var plan = BlockSpatialTransfers.prepareTranslation(subject, source, offset, permission);
            if (plan.status() != BlockSpatialTransfers.Status.READY || plan.preview() == null) return false;
            var id = plan.preview().id();
            try {
                return BlockSpatialTransfers.commit(subject, id, permission).transferred();
            } finally {
                BlockSpatialTransfers.cancel(subject, id);
            }
        });
    }

    static boolean editable(LivingEntity subject, ServerLevel level, BlockPos cell) {
        if (level.getBlockState(cell).getBlock() instanceof GameMasterBlock
                && !(subject instanceof ServerPlayer player && player.canUseGameMasterBlocks())) return false;
        return !(subject instanceof ServerPlayer player)
                || !player.blockActionRestricted(level, cell, player.gameMode.getGameModeForPlayer());
    }

    private static boolean consume(ServerLevel level, LivingEntity subject, Displacement displacement,
                                   BooleanSupplier transfer) {
        var samples = SAMPLES.get(subject);
        if (displacement == null || samples == null || COPYING.contains(subject)) return false;
        int now = level.getServer().getTickCount();
        // Identity matters: equivalent coordinates reconstructed from client data are not evidence.
        var sample = samples.stream().filter(s -> s.displacement == displacement && s.level == level
                && now - s.tick < SAMPLE_TICKS).findFirst().orElse(null);
        if (sample == null) return false;
        COPYING.add(subject);
        try {
            if (!transfer.getAsBoolean()) return false;
            samples.removeIf(s -> s == sample);
            return true;
        } finally {
            COPYING.remove(subject);
        }
    }

    public static boolean ownedProjectile(LivingEntity owner, Projectile shot) {
        return VectorProjectileFlight.admit(owner, shot) == TranslationReason.OK;
    }

    /** Revalidate a time lease without reapplying selection distance or requiring native steering. */
    public static boolean originalFlight(LivingEntity owner, Projectile shot) {
        return VectorProjectileFlight.originalFlight(owner, shot) && VectorProjectileFlight.moving(shot.getDeltaMovement());
    }

    public static ProjectileMove projectile(AbilityActorContext actor, Projectile shot, @Nullable Vec3 exit,
                                            @Nullable Vec3 direction, boolean execute) {
        return VectorProjectileFlight.direct(actor, shot, exit, direction, execute);
    }

    public static AbilityExecutionHandle bend(AbilityActorContext actor, Vec3 point, Vec3 direction,
                                                Consumer<Projectile> onSuccess) {
        var level = requireActor(actor);
        placement(level, actor.subject(), point);
        return VectorFlightGate.open(actor, point, null, point, direction, onSuccess);
    }

    public static AbilityExecutionHandle relay(AbilityActorContext actor, Vec3 entry, Vec3 incoming, Vec3 exit,
                                                 Vec3 outgoing, Consumer<Projectile> onSuccess) {
        var level = requireActor(actor);
        placement(level, actor.subject(), entry);
        placement(level, actor.subject(), exit);
        if (entry.distanceToSqr(exit) > 16 * 16 || entry.distanceToSqr(exit) < 1.0e-8) {
            throw new IllegalArgumentException("Relay separation must be positive and at most 16 blocks");
        }
        return VectorFlightGate.open(actor, entry, incoming, exit, outgoing, onSuccess);
    }

    private static void placement(ServerLevel level, LivingEntity actor, Vec3 point) {
        if (checkPlacement(level, actor, point) != TranslationReason.OK) {
            throw new IllegalArgumentException("Spatial point must be visible, loaded and within 24 blocks");
        }
    }

    static TranslationReason checkPlacement(ServerLevel level, LivingEntity actor, @Nullable Vec3 point) {
        if (point == null || !Double.isFinite(point.lengthSqr())) return TranslationReason.INVALID_OFFSET;
        var eye = actor.getEyePosition();
        if (eye.distanceToSqr(point) > 24 * 24) return TranslationReason.OUT_OF_RANGE;
        if (!loaded(level, new AABB(eye, point).inflate(.01))) return TranslationReason.UNLOADED;
        if (!permitted(level, actor, point)) return TranslationReason.PROTECTED;
        if (!level.noCollision(new AABB(point, point).inflate(.01))
                || level.clipIncludingBorder(new ClipContext(eye, point, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, actor)).getType() != HitResult.Type.MISS) return TranslationReason.BLOCKED;
        return TranslationReason.OK;
    }

    static boolean permitted(ServerLevel level, LivingEntity actor, Vec3 point) {
        var block = BlockPos.containing(point);
        return !StructureBackendRouter.privateBlockPosition(level, block)
                && actor.mayInteract(level, block) && level.mayInteract(actor, block);
    }

    static boolean loaded(ServerLevel level, AABB bounds) {
        if (bounds.minY < level.getMinY() || bounds.maxY > level.getMaxY()
                || !level.getWorldBorder().isWithinBounds(bounds)) return false;
        var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var max = BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ);
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (!level.hasChunk(x, z)) return false;
            }
        }
        return true;
    }

    private static ServerLevel requireActor(AbilityActorContext actor) {
        if (actor == null) throw new IllegalArgumentException("Missing spatial actor");
        return requireLevel(actor.subject());
    }

    private static ServerLevel requireLevel(LivingEntity subject) {
        if (subject == null || !(subject.level() instanceof ServerLevel level)) {
            throw new IllegalArgumentException("Missing server entity");
        }
        if (!level.getServer().isSameThread() || !live(subject, level)) {
            throw new IllegalStateException("Spatial effects require a live actor on the server thread");
        }
        return level;
    }

    static boolean live(LivingEntity subject, ServerLevel level) {
        return subject != null && subject.level() == level && !subject.isRemoved() && subject.isAlive()
                && !subject.isSpectator() && (!(subject instanceof ServerPlayer player) || !player.hasDisconnected())
                && level.getEntity(subject.getUUID()) == subject;
    }

    @SubscribeEvent
    public static void prune(ServerTickEvent.Post event) {
        var server = event.getServer();
        int now = server.getTickCount();
        if (now % 20 != 0) return;
        SAMPLES.values().removeIf(samples -> {
            samples.removeIf(s -> s.level.getServer() == server && now - s.tick >= SAMPLE_TICKS);
            return samples.isEmpty();
        });
        VectorFlightGate.prune(server);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getEntity() instanceof LivingEntity subject)) return;
        WATCHES.remove(subject);
        WATCHES.values().removeIf(watches -> {
            watches.removeIf(watch -> watch.observer == subject);
            return watches.isEmpty();
        });
        BLOCKS.values().removeIf(watches -> {
            watches.removeIf(watch -> {
                if (watch.observer != subject) return false;
                watch.closed = true;
                return true;
            });
            return watches.isEmpty();
        });
        SAMPLES.remove(subject);
        VectorFlightGate.closeFor(subject);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        var server = event.getServer();
        WATCHES.keySet().removeIf(subject -> subject.level().getServer() == server);
        BLOCKS.keySet().removeIf(key -> key.level.getServer() == server);
        SAMPLES.keySet().removeIf(subject -> subject.level().getServer() == server);
        COPYING.removeIf(subject -> subject.level().getServer() == server);
        VectorFlightGate.clear(server);
    }
}

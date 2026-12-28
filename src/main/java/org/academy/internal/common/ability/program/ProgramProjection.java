package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.entitycontrol.PerceptionDecision;
import org.academy.api.server.ability.HostileProjectiles;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.ability.mentalout.control.MentalPerceptionRuntime;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

/** A checked action origin, not a new player or a chunk ticket. Never resolve a miss in the caster's level. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramProjection {
    private static final Map<Object, Object> GENERATIONS = new WeakHashMap<>();
    private final ServerPlayer owner;
    private final ServerLevel level;
    private final Vec3 origin;
    private final BlockPos pos;
    private final Object generation;
    private final Block block;
    private final @Nullable WeakReference<BlockEntity> device;
    private final @Nullable EntityAnchor anchor;

    private ProgramProjection(ServerPlayer owner, ServerLevel level, Vec3 origin, LevelChunk chunk,
                              @Nullable EntityAnchor anchor) {
        this.owner = owner;
        this.level = level;
        this.origin = origin;
        pos = BlockPos.containing(origin);
        generation = generation(chunk);
        block = chunk.getBlockState(pos).getBlock();
        var machine = anchor == null ? chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) : null;
        device = machine == null ? null : new WeakReference<>(machine);
        this.anchor = anchor;
    }

    private record EntityAnchor(UUID id, Object generation, BlockPos start, Object chunkGeneration) {
        boolean chunkValid(ServerLevel level) {
            var chunk = loaded(level, start);
            return chunk != null && GENERATIONS.get(chunk) == chunkGeneration;
        }
    }

    private static @Nullable ProgramProjection projectEntity(ServerPlayer actor, ServerLevel level,
                                                              Vec3 origin, LevelChunk chunk, Entity entity) {
        var start = entity.blockPosition();
        var targetChunk = loaded(level, start);
        if (targetChunk == null) return null;
        var anchor = new EntityAnchor(entity.getUUID(), generation(entity), start, generation(targetChunk));
        return new ProgramProjection(actor, level, origin, chunk, anchor);
    }

    private static Object generation(Object subject) {
        return GENERATIONS.computeIfAbsent(Objects.requireNonNull(subject), ignored -> new Object());
    }

    @SubscribeEvent
    public static void unloaded(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel) {
            var chunk = event.getChunk();
            GENERATIONS.remove(chunk);
        }
    }

    @SubscribeEvent
    public static void left(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel) GENERATIONS.remove(event.getEntity());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent ignored) {
        GENERATIONS.clear();
    }

    static @Nullable ProgramProjection at(ServerPlayer player, ProgramWorldPosition address) {
        if (!ProgramSpacePolicy.canProject(player)) return null;
        return point(player, address, false);
    }

    public static ProgramProjection requirePoint(ServerPlayer actor, ProgramWorldPosition address) {
        if (!ProgramSpacePolicy.canProject(actor)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.QUERY_OUT_OF_RANGE, "position", "UNAUTHORIZED");
        }
        var point = point(actor, address, true);
        if (point == null) throw unavailable();
        return point;
    }

    private static @Nullable ProgramProjection point(ServerPlayer actor, ProgramWorldPosition address, boolean report) {
        var level = actor.level().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, address.dimension()));
        var origin = new Vec3(address.x(), address.y(), address.z());
        var pos = BlockPos.containing(origin);
        var chunk = level == null ? null : loaded(level, pos);
        if (chunk == null) return null;
        if (!level.mayInteract(actor, pos)) {
            if (report) throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_PROTECTED, "position", null);
            return null;
        }
        return new ProgramProjection(actor, level, origin, chunk, null);
    }

    static Handles handles(ProgramVmContext context) {
        return context.attachment(ProgramExecutionFrame.class).orElseThrow().projections();
    }

    static boolean remote(ServerPlayer actor, ProgramWorldPosition address, ProgramReach.Area area) {
        return !address.dimension().equals(actor.level().dimension().identifier())
                || !area.contains(new Vec3(address.x(), address.y(), address.z()));
    }

    static ProgramFactor entityFactor(ProgramVmContext context, ServerPlayer actor, ServerLevel level,
                                      Vec3 origin, Entity entity) {
        var target = targetAny(actor, level, origin, entity);
        return target == null ? ProgramFactor.Empty.INSTANCE : handles(context).issue(target);
    }

    public static @Nullable ProgramProjection target(ServerPlayer actor, ServerLevel level, Vec3 origin, LivingEntity target) {
        return target(actor, level, origin, (Entity) target);
    }

    public static @Nullable ProgramProjection target(ServerPlayer actor, ServerLevel level, Vec3 origin, Entity target) {
        var chunk = loaded(level, BlockPos.containing(origin));
        if (chunk == null || !ProgramSpacePolicy.canProject(actor) || !level.mayInteract(actor, BlockPos.containing(origin))
                || !(target instanceof LivingEntity living ? accepts(actor, level, living, true)
                : target instanceof Projectile shot && acceptsShot(actor, level, shot))) return null;
        return projectEntity(actor, level, origin, chunk, target);
    }

    /** Non-hostile loaded-space entity projection (items, vehicles, projectiles, allies, mobs). */
    public static @Nullable ProgramProjection targetAny(ServerPlayer actor, ServerLevel level, Vec3 origin, Entity target) {
        var originPos = BlockPos.containing(origin);
        var chunk = loaded(level, originPos);
        if (chunk == null || !ProgramSpacePolicy.canProject(actor) || !level.mayInteract(actor, originPos)
                || !acceptsEntity(actor, level, target, true)) return null;
        return projectEntity(actor, level, origin, chunk, target);
    }

    private static boolean acceptsShot(ServerPlayer actor, ServerLevel level, Projectile shot) {
        if (shot.level() != level || !shot.isAlive() || shot.isRemoved() || level.getEntity(shot.getUUID()) != shot
                || loaded(level, shot.blockPosition()) == null || !level.mayInteract(actor, shot.blockPosition())) return false;
        var owner = shot.getOwner();
        return owner == actor || owner instanceof LivingEntity living && accepts(actor, level, living, true)
                || owner == null && HostileProjectiles.isThreatTo(actor, shot);
    }

    public static @Nullable LevelChunk loaded(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) return null;
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    static boolean acceptsEntity(ServerPlayer actor, ServerLevel level, Entity entity, boolean requireAlive) {
        return entity != actor && entity.level() == level && actor.level().getServer() == level.getServer()
                && !entity.isRemoved() && !entity.isSpectator() && (!requireAlive || entity.isAlive())
                && level.getEntity(entity.getUUID()) == entity && loaded(level, entity.blockPosition()) != null
                && (!(entity instanceof LivingEntity living)
                || MentalPerceptionRuntime.decision(actor, living) != PerceptionDecision.HIDDEN)
                && level.mayInteract(actor, entity.blockPosition());
    }

    static boolean accepts(ServerPlayer actor, ServerLevel level, LivingEntity entity, boolean requireAlive) {
        return acceptsEntity(actor, level, entity, requireAlive)
                && !(entity instanceof Player other && (other.isCreative() || !actor.canHarmPlayer(other)))
                && !TeamRelations.areAllied(actor, entity) && !PvpSetting.shouldPrevent(actor, entity)
                && !CtaFriendlyFireWhitelist.shouldProtect(actor, entity);
    }

    public boolean validOrigin(ServerPlayer player) {
        if (player != owner || !ProgramSpacePolicy.canProject(player)
                || player.level().getServer().getLevel(level.dimension()) != level) return false;
        var chunk = loaded(level, pos);
        return chunk != null && GENERATIONS.get(chunk) == generation && level.mayInteract(player, pos);
    }

    public boolean permits(ServerPlayer actor, LivingEntity entity, boolean requireAlive) {
        if (anchor == null || !entity.getUUID().equals(anchor.id()) || !validOrigin(actor)
                || GENERATIONS.get(entity) != anchor.generation() || !accepts(actor, level, entity, requireAlive)) return false;
        return anchor.chunkValid(level);
    }

    public boolean permitsEntity(ServerPlayer actor, Entity entity, boolean requireAlive) {
        if (anchor == null || !entity.getUUID().equals(anchor.id()) || !validOrigin(actor)
                || GENERATIONS.get(entity) != anchor.generation() || !acceptsEntity(actor, level, entity, requireAlive)) return false;
        return anchor.chunkValid(level);
    }

    public boolean permitsShot(ServerPlayer actor, Projectile shot) {
        if (anchor == null || !shot.getUUID().equals(anchor.id()) || !validOrigin(actor)
                || GENERATIONS.get(shot) != anchor.generation() || !acceptsShot(actor, level, shot)) return false;
        return anchor.chunkValid(level);
    }

    public static ProgramProjection resolve(ProgramVmContext context, ProgramFactor factor) {
        return handles(context).require(factor);
    }

    public boolean permitsMovement(ServerPlayer actor, Entity entity, Vec3 destination,
                                   boolean continuous) {
        var end = BlockPos.containing(destination);
        if (!permitsEntity(actor, entity, true) || !level.mayInteract(actor, end)) return false;
        if (continuous && (!level.isPositionEntityTicking(entity.blockPosition())
                || !level.isPositionEntityTicking(end))) return false;
        var offset = destination.subtract(entity.position());
        var box = entity.getBoundingBox();
        if (!continuous) return loadedArea(level, box.move(offset).inflate(1));
        if (offset.lengthSqr() <= 64.0 * 64.0) {
            return loadedArea(level, box.expandTowards(offset).inflate(1));
        }
        return loadedSegment(level, box, offset);
    }

    /** Verifies every chunk intersected by the swept inflated footprint in bounded segments. */
    public static boolean loadedSegment(ServerLevel level, AABB startBox, Vec3 delta) {
        var length = delta.length();
        if (!Double.isFinite(length)) return false;
        if (length <= 32.0) {
            return loadedArea(level, startBox.minmax(startBox.move(delta)).inflate(1));
        }
        int steps = Math.max(1, (int) Math.ceil(length / 32.0));
        for (int i = 0; i < steps; i++) {
            var a = startBox.move(delta.scale((double) i / steps));
            var b = startBox.move(delta.scale((double) (i + 1) / steps));
            if (!loadedArea(level, a.minmax(b).inflate(1))) return false;
        }
        return true;
    }

    /** Bound collision/ray work independently of the addressed world's distance from the player. */
    public static boolean loadedArea(ServerLevel level, AABB box) {
        if (!level.getWorldBorder().isWithinBounds(box)
                || box.minY < level.getMinY() || box.maxY >= level.getMaxY()) return false;
        var min = BlockPos.containing(box.minX, box.minY, box.minZ);
        var max = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        int x0 = min.getX() >> 4, x1 = max.getX() >> 4, z0 = min.getZ() >> 4, z1 = max.getZ() >> 4;
        if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) > 256) return false;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    public boolean isEntityProjection() {
        return anchor != null;
    }

    public Entity requireEntity(ServerPlayer player) {
        if (anchor == null) throw unavailable();
        var entity = level.getEntity(anchor.id());
        if (entity == null || !permitsEntity(player, entity, true)) throw unavailable();
        return entity;
    }

    public LivingEntity requireLiving(ServerPlayer player) {
        if (anchor == null || !(level.getEntity(anchor.id()) instanceof LivingEntity entity)
                || !permitsEntity(player, entity, true)) throw unavailable();
        return entity;
    }

    public LivingEntity requireHostileLiving(ServerPlayer player) {
        if (anchor == null || !(level.getEntity(anchor.id()) instanceof LivingEntity entity)
                || !permits(player, entity, true)) throw unavailable();
        return entity;
    }

    public Projectile requireHostileProjectile(ServerPlayer player) {
        if (anchor == null || !(level.getEntity(anchor.id()) instanceof Projectile shot)
                || !permitsShot(player, shot)) throw unavailable();
        return shot;
    }

    public boolean blockAvailable(ServerPlayer player, boolean write) {
        if (anchor != null || !validOrigin(player) || write && !player.mayBuild()) return false;
        var chunk = loaded(level, pos);
        if (chunk == null || !chunk.getBlockState(pos).is(block)) return false;
        var current = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        return device == null ? current == null : current != null && !current.isRemoved() && current == device.get();
    }

    public BlockPos requireBlock(ServerPlayer player) {
        if (!blockAvailable(player, true)) throw unavailable();
        return pos;
    }

    boolean available(ServerPlayer actor, boolean write) {
        if (anchor == null) return blockAvailable(actor, write);
        var entity = level.getEntity(anchor.id());
        return entity != null && permitsEntity(actor, entity, true);
    }

    public ServerLevel level() { return level; }
    public Vec3 origin() { return origin; }

    public static ProgramActionFailure unavailable() {
        return new ProgramActionFailure(ProgramVmDiagnostic.WORLD_UNAVAILABLE, "UNLOADED");
    }

    static final class Handles {
        private final LinkedHashMap<ProgramFactor.Projection, ProgramProjection> values = new LinkedHashMap<>();
        final ProgramProjectionIndex.Cursors cursors = new ProgramProjectionIndex.Cursors();

        ProgramFactor.Projection issue(ProgramProjection target) {
            var point = target.origin;
            var address = new ProgramWorldPosition(target.level.dimension().identifier(), point.x, point.y, point.z);
            var handle = new ProgramFactor.Projection(UUID.randomUUID(), address,
                    Optional.ofNullable(target.anchor).map(EntityAnchor::id));
            if (values.size() == 4 * ProgramProjectionIndex.RESULT_LIMIT) values.pollFirstEntry();
            values.put(handle, target);
            return handle;
        }

        @Nullable ProgramProjection find(ProgramFactor factor) {
            return factor instanceof ProgramFactor.Projection handle ? values.get(handle) : null;
        }

        ProgramProjection require(ProgramFactor factor) {
            var projection = find(factor);
            if (projection == null) throw unavailable();
            return projection;
        }
    }
}

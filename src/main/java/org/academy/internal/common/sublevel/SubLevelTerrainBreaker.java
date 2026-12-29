package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureTerrainBreakPolicy;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.jetbrains.annotations.Contract;
import org.joml.Quaterniond;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/**
 * Server-side owner of soft-terrain destruction during real structure motion. An explicit
 * authorized actor is required; structures do not receive destruction rights just for moving.
 * A grant expires, so a discarded or orphaned structure cannot keep breaking terrain.
 */
public final class SubLevelTerrainBreaker {
    private static final long GRANT_TICKS = 20L * 45L;
    private static final long SCAN_INTERVAL_TICKS = 1L;
    private static final Map<SubLevelId, Grant> GRANTS = new HashMap<>();
    private static final Map<SubLevelId, Long> NEXT_SCAN = new HashMap<>();
    private static final Map<ServerLevel, Boolean> HOSTS = new WeakHashMap<>();
    private static volatile Predicate<Entity> nonPlayerPolicy = entity -> false;

    private SubLevelTerrainBreaker() {
    }

    /** Extension point for non-player controllers; the default is an explicit denial. */
    public static void setNonPlayerPolicy(Predicate<Entity> policy) {
        nonPlayerPolicy = policy == null ? entity -> false : policy;
    }

    /** Records the actor that currently owns this structure's motion. */
    public static void remember(ServerLevel host, SubLevelId id, Entity actor) {
        if (host == null || id == null || !(actor instanceof Player)) return;
        GRANTS.put(id, new Grant(actor.getUUID(), host.dimension(), host.getGameTime() + GRANT_TICKS));
        HOSTS.put(host, Boolean.TRUE);
    }

    public static void forget(SubLevelId id) {
        GRANTS.remove(id);
        NEXT_SCAN.remove(id);
    }

    public static void forgetHost(ServerLevel host) {
        HOSTS.remove(host);
        GRANTS.entrySet().removeIf(entry -> entry.getValue().dimension().equals(host.dimension()));
        // SubLevel ids are not dimension-qualified; only drop records that are already expired.
        long now = host.getGameTime();
        GRANTS.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now);
    }

    public static void clear() {
        GRANTS.clear();
        NEXT_SCAN.clear();
        HOSTS.clear();
    }

    /** Shared authorization gate used by scan/authorize/apply. */
    @Contract("_, null -> false")
    static boolean actorAllowed(ServerLevel host, @Nullable Entity actor) {
        if (actor == null || actor.isRemoved() || actor.level() != host || !actor.isAlive()) return false;
        if (actor instanceof ServerPlayer player) {
            return player.connection != null && DestroyBlocksSetting.canDestroyBlocks(player);
        }
        return actor instanceof Player player && DestroyBlocksSetting.isDestroyBlocksEnabled(player)
                && DestroyBlocksSetting.isServerBlockDestructionAllowed(host)
                || nonPlayerPolicy.test(actor);
    }

    /** Selection hint only; the actual destruction still goes through permission and events. */
    public static boolean canClearObstacle(ServerLevel host, Entity actor, BlockPos position) {
        return actorAllowed(host, actor) && hasChunkAt(host, position)
                && (!(actor instanceof Player player) || host.mayInteract(player, position))
                && SubLevelTerrainBreakPolicy.eligible(host, position, host.getBlockState(position));
    }

    /**
     * Clear authorized soft contacts before terrain colliders stop the body. Waiting until a
     * post-solver pose changes cannot break a leaf directly touching a lifting structure: the
     * solver first removes its velocity and the old sweep then sees no crossing at all.
     */
    public static void beforeStep(ServerLevel host, SubLevel subLevel,
                                  SubLevelPhysicsUniverse.Motion motion, List<AABB> localBoxes,
                                  double duration) {
        if (motion == null || motion.sleeping() || !GRANTS.containsKey(subLevel.id())) return;
        var linear = motion.linearVelocity();
        var angular = motion.angularVelocity();
        if (linear.x() * linear.x() + linear.y() * linear.y() + linear.z() * linear.z()
                + angular.x() * angular.x() + angular.y() * angular.y() + angular.z() * angular.z()
                < 1.0E-10) return;
        var current = subLevel.pose();
        var predicted = projectedPose(current, new Vec3(motion.localCenterOfMass().x(),
                        motion.localCenterOfMass().y(), motion.localCenterOfMass().z()),
                new Vec3(linear.x(), linear.y(), linear.z()),
                new Vec3(angular.x(), angular.y(), angular.z()), duration);
        sweep(host, subLevel, current, predicted, localBoxes);
    }

    /** Predict about the actual center of mass, not the lower grid corner. */
    static StructurePose projectedPose(StructurePose pose, Vec3 localCenterOfMass, Vec3 linearVelocity,
                                      Vec3 angularVelocity, double duration) {
        if (!Double.isFinite(duration) || duration <= 0.0) {
            throw new IllegalArgumentException("Terrain prediction duration must be positive and finite");
        }
        var rotation = pose.rotation();
        double angularSpeed = angularVelocity.length();
        if (angularSpeed > 1.0E-12) {
            rotation = new Quaterniond().rotationAxis(angularSpeed * duration,
                    angularVelocity.x / angularSpeed, angularVelocity.y / angularSpeed,
                    angularVelocity.z / angularSpeed).mul(rotation);
        }
        var orientation = new StructurePose(Vec3.ZERO, rotation);
        var center = pose.localToWorldPoint(localCenterOfMass).add(linearVelocity.scale(duration));
        return new StructurePose(center.subtract(orientation.localToWorldDirection(localCenterOfMass)), rotation);
    }

    /** At most one scan per tick; post-step calls remain a fallback for externally induced motion. */
    public static void sweep(ServerLevel host, SubLevel subLevel, StructurePose previous, StructurePose current,
                             List<AABB> localBoxes) {
        if (host == null || subLevel == null || previous == null || current == null || localBoxes.isEmpty()) return;
        if (previous.equals(current)) return;
        long now = host.getGameTime();
        long next = NEXT_SCAN.getOrDefault(subLevel.id(), 0L);
        if (now < next) return;
        NEXT_SCAN.put(subLevel.id(), now + SCAN_INTERVAL_TICKS);
        var actor = resolveActor(host, subLevel.id(), now);
        if (!actorAllowed(host, actor)) return;
        var reference = SubLevelStructureRefs.of(subLevel, host.dimension().identifier(),
                SubLevelActivationRegistry.find(subLevel.id())
                        .map(SubLevelActivationRegistry.Activation::generation).orElse(0L));
        var limits = new StructureTerrainBreakPolicy.Limits(
                Math.max(1, Integer.getInteger("academy.sublevel.softTerrainCells", 4_096)),
                Math.max(1, Integer.getInteger("academy.sublevel.softTerrainTests", 16_384)),
                Math.max(1, Integer.getInteger("academy.sublevel.softTerrainDestroyed", 48)));
        try {
            var sweep = SubLevelEnhancementBootstrap.TERRAIN_BREAKING.scan(host, reference,
                    previous, current, localBoxes, limits);
            if (sweep.candidates().isEmpty()) return;
            var plan = SubLevelEnhancementBootstrap.TERRAIN_BREAKING.authorize(host, actor, sweep,
                    !(actor instanceof Player player) || !player.hasInfiniteMaterials(),
                    limits);
            if (plan.permitted().isEmpty()) return;
            SubLevelEnhancementBootstrap.TERRAIN_BREAKING.apply(host, actor, plan, limits);
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.error("SubLevel terrain sweep failed for {}", subLevel.id(), failure);
        }
    }

    private static @Nullable Entity resolveActor(ServerLevel host, SubLevelId id, long now) {
        var grant = GRANTS.get(id);
        if (grant == null) return null;
        if (grant.expiresAt() < now || !grant.dimension().equals(host.dimension())) {
            GRANTS.remove(id);
            return null;
        }
        var player = host.getServer().getPlayerList().getPlayer(grant.actor());
        if (player != null && player.level() == host) return player;
        return host.getEntity(grant.actor());
    }

    private record Grant(UUID actor, ResourceKey<Level> dimension,
                         long expiresAt) {
    }
}

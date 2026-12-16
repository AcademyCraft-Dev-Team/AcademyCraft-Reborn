package org.academy.api.server.ability.program;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Server-owned spatial permissions for precision operations.
 *
 * <p>For a player-bound block, register a provider that looks up the player's binding,
 * checks that the binding is in their current dimension and its chunk is loaded, then
 * looks up the block entity and checks ownership. Pass that entity to {@link #atBlock}
 * and emit the returned sphere for each supported category and use.</p>
 */
public final class PrecisionOperationAreas {
    public static final double MAX_RADIUS = 256.0;
    public static final double MAX_EXTRA_RADIUS = 128.0;
    public static final int MAX_EXTRA_AREAS = 8;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<Identifier, Provider> PROVIDERS = new TreeMap<>();

    public enum Use {
        QUERY, ACTION
    }

    private PrecisionOperationAreas() {
    }

    /**
     * Called on the logical server thread for the current player, category and use. Supply only
     * areas the player is currently authorized to use in their current dimension. Do not load
     * chunks or retain the output consumer. Providers should make no changes to the world.
     */
    @FunctionalInterface
    public interface Provider {
        void collect(ServerPlayer player, Identifier category, Use use, Consumer<Sphere> output);
    }

    /** Registers a provider during mod setup. IDs are unique and evaluated in identifier order. */
    public static synchronized void register(Identifier id, Provider provider) {
        if (PROVIDERS.putIfAbsent(Objects.requireNonNull(id), Objects.requireNonNull(provider)) != null) {
            throw new IllegalArgumentException("Precision operation area provider already registered: " + id);
        }
    }

    /**
     * Resolves a sphere centered on a loaded block entity, without loading chunks.
     * The provider must check ownership before granting this sphere.
     */
    public static Optional<Sphere> atBlock(ServerPlayer player, BlockEntity anchor, double radius) {
        if (radius > MAX_EXTRA_RADIUS) throw new IllegalArgumentException("Bound area radius exceeds 128");
        var level = player.level();
        var pos = anchor.getBlockPos();
        if (anchor.isRemoved() || anchor.getLevel() != level || !level.hasChunkAt(pos)
                || level.getBlockEntity(pos) != anchor) return Optional.empty();
        return Optional.of(new Sphere(Vec3.atCenterOf(pos), radius));
    }

    /** Same-world precision endpoint. A projected endpoint never grants a chunk ticket. */
    public static boolean permits(ServerPlayer player, Identifier category, Use use, Vec3 point) {
        if (!Double.isFinite(point.lengthSqr())) return false;
        var level = player.level();
        var pos = BlockPos.containing(point);
        if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return false;
        return resolve(player, category, use).stream().anyMatch(area -> area.contains(point))
                || ProgramSpacePolicy.canProject(player) && level.mayInteract(player, pos);
    }

    /** The player-centered radius, after applying the player's precision operation attribute. */
    public static double playerRadius(ServerPlayer player, Identifier category, Use use) {
        return playerRadius((LivingEntity) player, category, use);
    }

    /** Shared client/server radius calculation using the entity's precision range attribute. */
    public static double playerRadius(@Nullable LivingEntity entity, Identifier category, Use use) {
        var limits = AbilityProgramDefinitions.require(category).spatialLimits();
        var attribute = entity == null ? null : entity.getAttribute(PlayerAttributes.PRECISION_OPERATION_RANGE_MULTIPLIER);
        var multiplier = attribute == null ? 1.0 : attribute.getValue();
        if (!Double.isFinite(multiplier)) multiplier = 1.0;
        var base = use == Use.QUERY ? limits.queryRange() : limits.actionRange();
        return Math.min(MAX_RADIUS, base * multiplier);
    }

    /** Resolves the current areas. Resolve again when validating deferred actions. */
    public static List<Sphere> resolve(ServerPlayer player, Identifier category, Use use) {
        var result = new ArrayList<Sphere>();
        result.add(new Sphere(player.position(), playerRadius(player, category, use)));
        List<Map.Entry<Identifier, Provider>> providers;
        synchronized (PrecisionOperationAreas.class) {
            providers = List.copyOf(PROVIDERS.entrySet());
        }
        for (var entry : providers) {
            if (result.size() > MAX_EXTRA_AREAS) break;
            var areas = new ArrayList<Sphere>();
            try {
                entry.getValue().collect(player, category, use, area -> {
                    var pos = BlockPos.containing(area.center());
                    var level = player.level();
                    if (area.radius() <= MAX_EXTRA_RADIUS && areas.size() + result.size() <= MAX_EXTRA_AREAS
                            && level.isInWorldBounds(pos) && level.hasChunkAt(pos)) areas.add(area);
                });
                result.addAll(areas);
            } catch (RuntimeException failure) {
                LOGGER.warn("Precision operation area provider {} failed", entry.getKey(), failure);
            }
        }
        return List.copyOf(result);
    }

    public record Sphere(Vec3 center, double radius) {
        public Sphere {
            Objects.requireNonNull(center, "center");
            if (!Double.isFinite(center.x) || !Double.isFinite(center.y) || !Double.isFinite(center.z)
                    || !Double.isFinite(radius) || radius <= 0.0 || radius > MAX_RADIUS) {
                throw new IllegalArgumentException("Invalid precision operation sphere");
            }
        }

        public boolean contains(Vec3 point) {
            return point.distanceToSqr(center) <= radius * radius;
        }

        public boolean intersects(AABB bounds) {
            return bounds.distanceToSqr(center) <= radius * radius;
        }
    }
}

package org.academy.api.server.ability.program;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.AcademyServices;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

public final class PrecisionOperationAreas {
    public static final double MAX_RADIUS = 256.0;
    public static final double MAX_EXTRA_RADIUS = 128.0;
    public static final int MAX_EXTRA_AREAS = 8;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ResourceLocation, Provider> PROVIDERS = new TreeMap<>();

    public enum Use {
        QUERY, ACTION
    }

    private PrecisionOperationAreas() {
    }

    @FunctionalInterface
    public interface Provider {
        void collect(ServerPlayer player, ResourceLocation category, Use use, Consumer<Sphere> output);
    }

    public static synchronized void register(ResourceLocation id, Provider provider) {
        if (PROVIDERS.putIfAbsent(Objects.requireNonNull(id), Objects.requireNonNull(provider)) != null) {
            throw new IllegalArgumentException("Precision operation area provider already registered: " + id);
        }
    }

    public static Optional<Sphere> atBlock(ServerPlayer player, BlockEntity anchor, double radius) {
        if (radius > MAX_EXTRA_RADIUS) throw new IllegalArgumentException("Bound area radius exceeds 128");
        var level = player.serverLevel();
        var pos = anchor.getBlockPos();
        if (anchor.isRemoved() || anchor.getLevel() != level || !level.hasChunkAt(pos)
                || level.getBlockEntity(pos) != anchor) return Optional.empty();
        return Optional.of(new Sphere(Vec3.atCenterOf(pos), radius));
    }

    public static boolean permits(ServerPlayer player, ResourceLocation category, Use use, Vec3 point) {
        if (!Double.isFinite(point.lengthSqr())) return false;
        var level = player.serverLevel();
        var pos = BlockPos.containing(point);
        if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return false;
        return resolve(player, category, use).stream().anyMatch(area -> area.contains(point))
                || ProgramSpacePolicy.canProject(player) && level.mayInteract(player, pos);
    }

    public static double playerRadius(ServerPlayer player, ResourceLocation category, Use use) {
        return playerRadius((LivingEntity) player, category, use);
    }

    public static double playerRadius(@Nullable LivingEntity entity, ResourceLocation category, Use use) {
        var limits = AcademyServices.PROGRAM_CATALOGS.require(category).spatialLimits();
        var attribute = entity == null ? null : entity.getAttribute(PlayerAttributes.PRECISION_OPERATION_RANGE_MULTIPLIER);
        var multiplier = attribute == null ? 1.0 : attribute.getValue();
        if (!Double.isFinite(multiplier)) multiplier = 1.0;
        var base = use == Use.QUERY ? limits.queryRange() : limits.actionRange();
        return Math.min(MAX_RADIUS, base * multiplier);
    }

    public static List<Sphere> resolve(ServerPlayer player, ResourceLocation category, Use use) {
        var result = new ArrayList<Sphere>();
        result.add(new Sphere(player.position(), playerRadius(player, category, use)));
        List<Map.Entry<ResourceLocation, Provider>> providers;
        synchronized (PrecisionOperationAreas.class) {
            providers = List.copyOf(PROVIDERS.entrySet());
        }
        for (var entry : providers) {
            if (result.size() > MAX_EXTRA_AREAS) break;
            var areas = new ArrayList<Sphere>();
            try {
                entry.getValue().collect(player, category, use, area -> {
                    var pos = BlockPos.containing(area.center());
                    var level = player.serverLevel();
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

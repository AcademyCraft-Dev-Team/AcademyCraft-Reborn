package org.academy.api.common.structure;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructurePhysics {
    public static final double MAX_REGION_AXIS = 24.0;

    private StructurePhysics() {
    }

    public static Optional<String> physicalBackendProblem(MinecraftServer server) {
        return STRUCTURES.regions().physicalBackendProblem(server);
    }

    public static Optional<StructurePhysicsRegion> activeRegion(ServerLevel host, StructureRef reference) {
        return STRUCTURES.regions().activeRegion(host, reference);
    }

    public static Optional<StructurePhysicsRegion> attachedRegion(ServerLevel host, StructureRef reference) {
        return STRUCTURES.regions().attachedRegion(host, reference);
    }

    public static StructurePhysicsRegion adoptExistingRegion(ServerLevel host, StructureRef reference) {
        return STRUCTURES.regions().adoptExistingRegion(host, reference);
    }

    public static @Nullable AABB adoptionBounds(AABB previous, AABB required) {
        if (required.getXsize() > MAX_REGION_AXIS || required.getYsize() > MAX_REGION_AXIS
                || required.getZsize() > MAX_REGION_AXIS) return null;
        double x = Math.max(previous.getXsize(), required.getXsize());
        double y = Math.max(previous.getYsize(), required.getYsize());
        double z = Math.max(previous.getZsize(), required.getZsize());
        double minX = Math.clamp(previous.minX, required.maxX - x, required.minX);
        double minY = Math.clamp(previous.minY, required.maxY - y, required.minY);
        double minZ = Math.clamp(previous.minZ, required.maxZ - z, required.minZ);
        return new AABB(minX, minY, minZ, minX + x, minY + y, minZ + z);
    }

    public static StructurePhysicsRegion openRegion(ServerLevel host, AABB bounds) {
        return STRUCTURES.regions().openRegion(host, bounds);
    }

    public static Optional<AABB> savedRegionBounds(ServerLevel host) {
        return STRUCTURES.regions().savedRegionBounds(host);
    }

    public static List<StructurePhysicsRegionInfo> savedRegions(ServerLevel host) {
        return STRUCTURES.regions().savedRegions(host);
    }

    public static StructurePhysicsRegion resumeRegion(ServerLevel host) {
        return STRUCTURES.regions().resumeRegion(host);
    }

    public static StructurePhysicsRegion resumeRegion(ServerLevel host, UUID regionId) {
        return STRUCTURES.regions().resumeRegion(host, regionId);
    }

    public static StructurePhysicsRecovery recoverFailedRegion(ServerLevel host, UUID regionId) {
        return STRUCTURES.regions().recoverFailedRegion(host, regionId);
    }

    public static boolean discardSavedRegion(ServerLevel host) {
        return STRUCTURES.regions().discardSavedRegion(host);
    }

    public static boolean discardSavedRegion(ServerLevel host, UUID regionId) {
        return STRUCTURES.regions().discardSavedRegion(host, regionId);
    }

    public static void requireBounds(AABB bounds) {
        Objects.requireNonNull(bounds, "bounds");
        if (!Double.isFinite(bounds.minX) || !Double.isFinite(bounds.minY) || !Double.isFinite(bounds.minZ)
                || !Double.isFinite(bounds.maxX) || !Double.isFinite(bounds.maxY) || !Double.isFinite(bounds.maxZ)
                || invalidLength(bounds.maxX - bounds.minX) || invalidLength(bounds.maxY - bounds.minY)
                || invalidLength(bounds.maxZ - bounds.minZ)) {
            throw new IllegalArgumentException("Physics region axes must be finite, positive and at most 24 blocks");
        }
    }

    private static boolean invalidLength(double length) {
        return !Double.isFinite(length) || length <= 0 || length > MAX_REGION_AXIS;
    }
}

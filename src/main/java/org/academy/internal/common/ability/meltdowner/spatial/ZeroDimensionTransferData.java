package org.academy.internal.common.ability.meltdowner.spatial;

import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.jspecify.annotations.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Bounded wire/persistent values. World ownership, permissions and plan tokens are resolved server-side. */
public final class ZeroDimensionTransferData {
    public static final Gson JSON = new Gson();
    private ZeroDimensionTransferData() {}

    public enum Mode { CUT, SEND, FETCH }
    public enum Target { ENTITY, BLOCKS, SELF }

    /** Inclusive corners in either order, with a bounded volume before enumeration. */
    public static List<BlockPos> selection(BlockPos first, BlockPos second, int maximumSpan) {
        if (maximumSpan < 1 || maximumSpan > 4 || Math.abs((long) first.getX() - second.getX()) >= maximumSpan
                || Math.abs((long) first.getY() - second.getY()) >= maximumSpan
                || Math.abs((long) first.getZ() - second.getZ()) >= maximumSpan) throw new IllegalArgumentException("selection_span");
        return BlockPos.betweenClosedStream(first, second).map(BlockPos::immutable).toList();
    }

    public record Point(String dimension, double x, double y, double z) {
        public Point {
            Objects.requireNonNull(dimension);
            if (dimension.length() > 128 || Identifier.tryParse(dimension) == null || !Double.isFinite(x)
                    || !Double.isFinite(y) || !Double.isFinite(z) || Math.abs(x) > 30_000_000
                    || Math.abs(z) > 30_000_000 || Math.abs(y) > 1_000_000) throw new IllegalArgumentException("Invalid dimension address");
        }
        public EntitySpatialTransfers.Address address() {
            return new EntitySpatialTransfers.Address(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimension)), new Vec3(x, y, z));
        }
        public BlockPos block() { return BlockPos.containing(x, y, z); }
        public static Point of(EntitySpatialTransfers.Address address) {
            return new Point(address.dimension().identifier().toString(), address.position().x, address.position().y, address.position().z);
        }
    }

    public record Settings(Mode mode, Target target, Point remote, int width, int height, int depth, int rotation,
                           double forward, double up, double side, @Nullable Point first, @Nullable Point second) {
        public Settings {
            Objects.requireNonNull(mode);
            Objects.requireNonNull(target);
            Objects.requireNonNull(remote);
            if (width < 1 || width > 4 || height < 1 || height > 4 || depth < 1 || depth > 4
                    || rotation < 0 || rotation > 3 || !Double.isFinite(forward) || !Double.isFinite(up) || !Double.isFinite(side)
                    || forward < 1 || forward * forward + up * up + side * side > 64) throw new IllegalArgumentException("Invalid migration geometry");
        }
        public Settings remote(Point point) {
            return new Settings(mode, target, point, width, height, depth, rotation, forward, up, side, first, second);
        }
        public Settings corners(@Nullable Point a, @Nullable Point b) {
            return new Settings(mode, target, remote, width, height, depth, rotation, forward, up, side, a, b);
        }
        public Settings mode(Mode value) {
            return new Settings(value, target, remote, width, height, depth, rotation, forward, up, side, first, second);
        }
        public static Settings defaults(Point point) {
            return new Settings(Mode.CUT, Target.ENTITY, point, 1, 1, 1, 0, 3, 0, 0, null, null);
        }
    }

    public record Mark(String name, Point point) {
        public Mark {
            Objects.requireNonNull(name);
            Objects.requireNonNull(point);
            if (name.isBlank() || name.length() > 32) throw new IllegalArgumentException("Invalid coordinate name");
        }
    }

    public record Profile(Settings settings, List<Mark> marks, Set<UUID> consent) {
        public Profile {
            Objects.requireNonNull(settings);
            marks = List.copyOf(marks);
            consent = Set.copyOf(consent);
            if (marks.size() > 8 || consent.size() > 64) throw new IllegalArgumentException("Profile budget");
        }
    }

    public record Box(double x0, double y0, double z0, double x1, double y1, double z1) {
        public AABB bounds() { return new AABB(x0, y0, z0, x1, y1, z1); }
        static Box of(AABB box) { return new Box(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ); }
    }

    public record Session(UUID id, SpatialTransferOperations.Status status, String detail, int remaining,
                          @Nullable Point source, @Nullable Point destination,
                          List<SpatialTransferOperations.Candidate> candidates,
                          List<Point> sourceBlocks, List<Point> destinationBlocks,
                          SpatialTransferOperations.@Nullable Quote quote, @Nullable UUID target, @Nullable Box bounds) {
        public static Session of(SpatialTransferOperations.Handle handle, MinecraftServer server) {
            var preview = handle.preview();
            var world = preview == null ? null : server.getLevel(preview.source().dimension());
            var entity = world == null || preview.target() == null ? null : world.getEntity(preview.target());
            Point source = preview == null ? null : Point.of(preview.source());
            if (entity != null) source = new Point(world.dimension().identifier().toString(), entity.getX(), entity.getY(), entity.getZ());
            return new Session(handle.id(), handle.status(), handle.detail(), handle.remainingTicks(),
                    source, preview == null ? null : Point.of(preview.destination()),
                    preview == null ? List.of() : preview.candidates(),
                    preview == null ? List.of() : preview.sourceBlocks().stream().map(position -> new Point(
                            preview.source().dimension().identifier().toString(), position.getX(), position.getY(), position.getZ())).toList(),
                    preview == null ? List.of() : preview.destinationBlocks().stream().map(position -> new Point(
                            preview.destination().dimension().identifier().toString(), position.getX(), position.getY(), position.getZ())).toList(),
                    preview == null ? null : preview.quote(), preview == null ? null : preview.target(),
                    entity == null ? null : Box.of(entity.getBoundingBox()));
        }
    }

    public record State(Settings settings, List<Mark> marks, List<String> dimensions, List<String> consent,
                        int maximumSpan, float availableCp, boolean enabled, boolean open,
                        String message, @Nullable Session session) {}
}

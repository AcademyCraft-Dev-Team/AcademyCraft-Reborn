package org.academy.internal.common.structure;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureHandle;
import org.academy.api.common.structure.StructureLifecycle;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.server.time.TemporalReplayAdapter;
import org.academy.api.server.time.TemporalService;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.structure.BlockStructureEntity;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.Optional;

public final class StructureTemporalReplayAdapter implements TemporalReplayAdapter {
    private static final int POSE_BYTES = 2 * Long.BYTES + 7 * Double.BYTES;

    private StructureTemporalReplayAdapter() {
    }

    public static void register(TemporalService service) {
        var adapter = new StructureTemporalReplayAdapter();
        service.registerReplayAdapter(AcademyCraft.academy("block_structure"), EntityTypes.BLOCK_STRUCTURE.get(), adapter);
        service.registerReplayAdapter(AcademyCraft.academy("native_structure_projection"),
                EntityTypes.NATIVE_STRUCTURE_PROJECTION.get(), adapter);
    }

    private static Optional<StructureHandle> detached(Entity entity) {
        if (!(entity instanceof NativeStructureProjectionEntity projection)
                || !(entity.level() instanceof ServerLevel host) || entity.isRemoved()) return Optional.empty();
        var state = projection.viewState();
        if (!state.reference().dimension().equals(host.dimension().identifier())) return Optional.empty();
        return NativeStructureRuntime.existing(host.getServer())
                .flatMap(runtime -> runtime.replayHandle(state.reference(), state.runtimeId()))
                .filter(handle -> handle.lifecycle() == StructureLifecycle.ACTIVE);
    }

    @Override
    public byte @Nullable [] capture(Entity entity) {
        if (entity instanceof BlockStructureEntity structure) {
            return structure.isTransferPending() || structure.isRemoved() ? null : structure.replayState();
        }
        var handle = detached(entity).orElse(null);
        if (handle == null) return null;
        var pose = handle.pose();
        var origin = pose.worldOrigin();
        return ByteBuffer.allocate(POSE_BYTES)
                .putLong(handle.runtimeId().getMostSignificantBits()).putLong(handle.runtimeId().getLeastSignificantBits())
                .putDouble(origin.x).putDouble(origin.y).putDouble(origin.z)
                .putDouble(pose.rotationX()).putDouble(pose.rotationY()).putDouble(pose.rotationZ()).putDouble(pose.rotationW())
                .array();
    }

    @Override
    public boolean restore(Entity entity, byte[] value) {
        if (entity instanceof BlockStructureEntity structure) return structure.restoreReplayState(value);
        if (value.length != POSE_BYTES) return false;
        var handle = detached(entity).orElse(null);
        if (handle == null) return false;
        var data = ByteBuffer.wrap(value);
        if (data.getLong() != handle.runtimeId().getMostSignificantBits()
                || data.getLong() != handle.runtimeId().getLeastSignificantBits()) return false;
        try {
            var origin = new Vec3(data.getDouble(), data.getDouble(), data.getDouble());
            handle.setPose(new StructurePose(origin, data.getDouble(), data.getDouble(), data.getDouble(), data.getDouble()));
            return true;
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            return false;
        }
    }
}

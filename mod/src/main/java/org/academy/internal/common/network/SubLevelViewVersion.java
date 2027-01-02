package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.SpaceBlockRef;
import org.academy.api.common.structure.StructureHit;
import org.academy.internal.common.sublevel.*;
import org.jspecify.annotations.Nullable;
import java.util.UUID;

public record SubLevelViewVersion(UUID runtimeId, long geometryRevision) {
    public static final SubLevelViewVersion EMPTY = new SubLevelViewVersion(new UUID(0, 0), 0);

    public SubLevelViewVersion {
        if (geometryRevision < 0) throw new IllegalArgumentException("Negative geometry revision");
    }

    public static SubLevelViewVersion of(SubLevel body) {
        return new SubLevelViewVersion(SubLevelActivationRegistry.activation(body.id()).runtimeId(), body.geometryRevision());
    }

    static SubLevelViewVersion read(ByteBuf input) {
        return new SubLevelViewVersion(new UUID(input.readLong(), input.readLong()), input.readLong());
    }

    void write(ByteBuf output) {
        output.writeLong(runtimeId.getMostSignificantBits());
        output.writeLong(runtimeId.getLeastSignificantBits());
        output.writeLong(geometryRevision);
    }

    @Nullable StructureHit observation(ServerPlayer player, SubLevelId id, BlockPos local, Direction face, Vec3 point, boolean inside) {
        var runtime = SubLevelServer.runtime(player.serverLevel()).orElse(null);
        var body = runtime == null ? null : runtime.get(id).orElse(null);
        var activation = SubLevelActivationRegistry.find(id).orElse(null);
        if (body == null || activation == null || !activation.runtimeId().equals(runtimeId)
                || geometryRevision != body.geometryRevision() || !new AABB(local).inflate(.75).contains(point))
            return null;
        var ref = SubLevelStructureRefs.of(body, player.level().dimension().location(), activation.generation());
        return new StructureHit(new SpaceBlockRef(ref, local), runtimeId, geometryRevision, body.pose(),
                face, point, body.pose().localToWorldPoint(point), inside);
    }
}

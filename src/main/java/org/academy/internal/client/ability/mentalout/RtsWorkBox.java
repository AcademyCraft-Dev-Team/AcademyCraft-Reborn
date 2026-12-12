package org.academy.internal.client.ability.mentalout;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.entitycontrol.BlockWorkRegion;

/** Inclusive grid bounds. Moving one face keeps the opposite face and both other axes fixed. */
record RtsWorkBox(BlockPos first, BlockPos last) {
    static BlockPos corner(BlockPos anchor, Vec3 point, boolean hide) {
        int span = (hide ? 32 : BlockWorkRegion.MAX_AXIS_LENGTH) - 1;
        return new BlockPos((int) Math.clamp(Math.floor(point.x), anchor.getX() - span, anchor.getX() + span),
                anchor.getY(), (int) Math.clamp(Math.floor(point.z), anchor.getZ() - span, anchor.getZ() + span));
    }

    RtsWorkBox resize(Direction face, int steps, int minY, int maxY) {
        int x = last.getX() - first.getX() + 1;
        int y = last.getY() - first.getY() + 1;
        int z = last.getZ() - first.getZ() + 1;
        if (x < 1 || y < 1 || z < 1) return this;
        int length = face.getAxis().choose(x, y, z);
        long area = switch (face.getAxis()) {
            case X -> (long) y * z;
            case Y -> (long) x * z;
            case Z -> (long) x * y;
        };
        int limit = (int) Math.min(BlockWorkRegion.MAX_AXIS_LENGTH, BlockWorkRegion.MAX_VOLUME / area);
        if (face == Direction.UP) limit = Math.min(limit, maxY - first.getY());
        if (face == Direction.DOWN) limit = Math.min(limit, last.getY() - minY + 1);
        if (limit < 1) return this;
        int delta = Math.clamp((long) length + steps, 1, limit) - length;
        return face.getAxisDirection() == Direction.AxisDirection.POSITIVE
                ? new RtsWorkBox(first, last.relative(face, delta))
                : new RtsWorkBox(first.relative(face, delta), last);
    }
}

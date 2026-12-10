package org.academy.internal.common.erosion;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.entity.EntityTypes;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.Identifier;

public final class ErosionFragment extends Entity {
    public record Source(UUID entity, Identifier type) {
        static final Codec<Source> CODEC = RecordCodecBuilder.create(i -> i.group(
                net.minecraft.core.UUIDUtil.CODEC.fieldOf("entity").forGetter(Source::entity),
                Identifier.CODEC.fieldOf("type").forGetter(Source::type)).apply(i, Source::new));
    }
    public record Piece(Vec3 offset, Vec3 size, org.joml.Quaternionfc rotation, BlockState material, int bodyPart, MaterialGrid grid,
                        Optional<Source> source) {
        public static final Codec<Piece> CODEC = RecordCodecBuilder.create(i -> i.group(
                Vec3.CODEC.fieldOf("offset").forGetter(Piece::offset), Vec3.CODEC.fieldOf("size").forGetter(Piece::size),
                net.minecraft.util.ExtraCodecs.QUATERNIONF.fieldOf("rotation").forGetter(Piece::rotation),
                BlockState.CODEC.fieldOf("material").forGetter(Piece::material),
                Codec.INT.fieldOf("part").forGetter(Piece::bodyPart), MaterialGrid.CODEC.fieldOf("grid").forGetter(Piece::grid),
                Source.CODEC.optionalFieldOf("source").forGetter(Piece::source)
        ).apply(i, Piece::new));

        public Piece(Vec3 offset, Vec3 size, org.joml.Quaternionfc rotation, BlockState material, int bodyPart, MaterialGrid grid) {
            this(offset, size, rotation, material, bodyPart, grid, Optional.empty());
        }
        static Piece block(BlockPos offset, BlockState state, MaterialGrid grid) {
            return new Piece(Vec3.atLowerCornerOf(offset), new Vec3(1, 1, 1), new Quaternionf(), state, -1, grid);
        }
        Piece relativeTo(Vec3 center) { return new Piece(offset.subtract(center), size, rotation, material, bodyPart, grid, source); }
        public Vec3 point(Vec3 unit) {
            return offset.add(new Vec3(rotation.transform(unit.multiply(size).toVector3f())));
        }
        AABB bounds() {
            var box = grid.shape().bounds();
            AABB bounds = null;
            for (int i = 0; i < 8; i++) {
                var p = point(new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY,
                        (i & 4) == 0 ? box.minZ : box.maxZ));
                var corner = new AABB(p, p);
                bounds = bounds == null ? corner : bounds.minmax(corner);
            }
            return bounds;
        }
    }

    private AABB localBounds;
    private List<Piece> cached;
    public ErosionFragment(EntityType<?> type, Level level) { super(type, level); }

    public static boolean spawn(ServerLevel level, Vec3 origin, List<Piece> pieces, Vec3 velocity, float yaw) {
        if (pieces.isEmpty()) return false;
        var bounds = pieces.stream().map(Piece::bounds).reduce(AABB::minmax).orElseThrow();
        var base = new Vec3(bounds.getCenter().x, bounds.minY, bounds.getCenter().z);
        var entity = new ErosionFragment(EntityTypes.EROSION_FRAGMENT.get(), level);
        entity.setData(AttachmentTypes.FRAGMENT_PIECES, pieces.stream().map(p -> p.relativeTo(base)).toList());
        entity.setPos(origin.add(base));
        entity.setDeltaMovement(velocity);
        entity.setYRot(yaw);
        return level.addFreshEntity(entity);
    }

    public List<Piece> pieces() { return getData(AttachmentTypes.FRAGMENT_PIECES); }
    public java.util.Optional<Vec3> trace(Vec3 from, Vec3 to, double radius) {
        if (!isPickable()) return Optional.empty();
        Vec3 nearest = null;
        for (var piece : pieces()) {
            var start = piece.rotation.transformInverse(from.subtract(position()).subtract(piece.offset).toVector3f());
            var end = piece.rotation.transformInverse(to.subtract(position()).subtract(piece.offset).toVector3f());
            var inverse = new Vec3(1/piece.size.x, 1/piece.size.y, 1/piece.size.z);
            var a = new Vec3(start).multiply(inverse);
            if (piece.grid.solid((int)Math.floor(a.x*16), (int)Math.floor(a.y*16), (int)Math.floor(a.z*16))) return java.util.Optional.of(from);
            var hit = piece.grid.sweptShape(ProjectileClearance.normalized(radius, piece.size)).clip(a, new Vec3(end).multiply(inverse), BlockPos.ZERO);
            if (hit == null) continue;
            var point = piece.point(hit.getLocation()).add(position());
            if (nearest == null || point.distanceToSqr(from) < nearest.distanceToSqr(from)) nearest = point;
        }
        return java.util.Optional.ofNullable(nearest);
    }
    @Override protected AABB makeBoundingBox(Vec3 position) {
        if (!hasData(AttachmentTypes.FRAGMENT_PIECES)) return super.makeBoundingBox(position);
        var pieces = pieces();
        if (cached != pieces) {
            cached = pieces;
            localBounds = pieces.stream().map(Piece::bounds).reduce(AABB::minmax).orElse(null);
        }
        return localBounds == null ? super.makeBoundingBox(position) : localBounds.move(position);
    }
    @Override public void tick() {
        if (level() instanceof ServerLevel server && !isPickable()) {
            // Old terrain bodies store relative positions, not their original world coordinates.
            for (var piece : pieces()) {
                if (!piece.material.isAir() && piece.grid.sameOccupancy(BeamErosion.original(piece.material))) {
                    Block.popResource(server, blockPosition(), new ItemStack(piece.material.getBlock()));
                }
            }
            discard();
            return;
        }
        super.tick();
        if (level().isClientSide()) { setBoundingBox(makeBoundingBox(position())); return; }
        if (onGround() && getDeltaMovement().lengthSqr() < 1e-8 && tickCount % 10 != 0) return;
        var motion = getDeltaMovement().add(0, -.04, 0);
        move(MoverType.SELF, motion);
        setDeltaMovement(onGround() ? new Vec3(motion.x * .5, 0, motion.z * .5) : motion.scale(.98));
    }
    @Override public boolean isPickable() {
        return hasData(AttachmentTypes.FRAGMENT_PIECES)
                && !pieces().isEmpty() && (pieces().getFirst().bodyPart() >= 0 || pieces().getFirst().source().isPresent());
    }
    @Override public boolean canBeCollidedWith(@Nullable Entity other) { return isPickable(); }
    @Override public boolean hurtServer(ServerLevel level, DamageSource damage, float amount) { return false; }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected void readAdditionalSaveData(ValueInput input) {}
    @Override protected void addAdditionalSaveData(ValueOutput output) {}
}

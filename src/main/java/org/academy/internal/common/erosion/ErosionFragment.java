package org.academy.internal.common.erosion;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ExtraCodecs;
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
import org.joml.Quaternionfc;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.Identifier;

public final class ErosionFragment extends Entity {
    public record Source(UUID entity, Identifier type) {
        static final Codec<Source> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("entity").forGetter(Source::entity),
                Identifier.CODEC.fieldOf("type").forGetter(Source::type)).apply(i, Source::new));
    }
    public record Piece(Vec3 offset, Vec3 size, Quaternionfc rotation, BlockState material, int bodyPart, MaterialGrid grid,
                        Optional<Source> source) {
        public static final Codec<Piece> CODEC = RecordCodecBuilder.create(i -> i.group(
                Vec3.CODEC.fieldOf("offset").forGetter(Piece::offset), Vec3.CODEC.fieldOf("size").forGetter(Piece::size),
                ExtraCodecs.QUATERNIONF.fieldOf("rotation").forGetter(Piece::rotation),
                BlockState.CODEC.fieldOf("material").forGetter(Piece::material),
                Codec.INT.fieldOf("part").forGetter(Piece::bodyPart), MaterialGrid.CODEC.fieldOf("grid").forGetter(Piece::grid),
                Source.CODEC.optionalFieldOf("source").forGetter(Piece::source)
        ).apply(i, Piece::new));

        public Piece(Vec3 offset, Vec3 size, Quaternionfc rotation, BlockState material, int bodyPart, MaterialGrid grid) {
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

    public static final int LIFETIME_TICKS = 200;
    private static final int MAX_NEARBY = 64;
    private boolean loadedFromSave;
    private AABB localBounds;
    private List<Piece> cached;
    public ErosionFragment(EntityType<?> type, Level level) { super(type, level); }

    public static boolean spawn(ServerLevel level, Vec3 origin, List<Piece> pieces, Vec3 velocity, float yaw) {
        if (pieces.isEmpty()) return false;
        var bounds = pieces.stream().map(Piece::bounds).reduce(AABB::minmax).orElseThrow();
        var base = new Vec3(bounds.getCenter().x, bounds.minY, bounds.getCenter().z);
        var position = origin.add(base);
        var nearby = new ArrayList<ErosionFragment>();
        level.getEntities(EntityTypes.EROSION_FRAGMENT.get(), new AABB(position, position).inflate(8),
                Entity::isAlive, nearby, MAX_NEARBY);
        if (nearby.size() >= MAX_NEARBY) {
            Collections.max(nearby, Comparator.comparingInt(fragment -> fragment.tickCount)).discard();
        }
        var entity = new ErosionFragment(EntityTypes.EROSION_FRAGMENT.get(), level);
        entity.setData(AttachmentTypes.FRAGMENT_PIECES, pieces.stream().map(p -> p.relativeTo(base)).toList());
        entity.setPos(position);
        entity.setDeltaMovement(velocity);
        entity.setYRot(yaw);
        return level.addFreshEntity(entity);
    }

    public List<Piece> pieces() { return getData(AttachmentTypes.FRAGMENT_PIECES); }
    @Override protected @NonNull AABB makeBoundingBox(@NonNull Vec3 position) {
        if (!hasData(AttachmentTypes.FRAGMENT_PIECES)) return super.makeBoundingBox(position);
        var pieces = pieces();
        if (cached != pieces) {
            cached = pieces;
            localBounds = pieces.stream().map(Piece::bounds).reduce(AABB::minmax).orElse(null);
        }
        return localBounds == null ? super.makeBoundingBox(position) : localBounds.move(position);
    }
    @Override public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!(level() instanceof ServerLevel level)) return;
        if (loadedFromSave && isBodyFragment()) {
            discard();
            return;
        }
        ErosionRecovery.trackFragment(level, this);
    }

    @Override public void tick() {
        if (level() instanceof ServerLevel server && !isBodyFragment()) {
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
        if (tickCount >= LIFETIME_TICKS) {
            discard();
            return;
        }
        if (onGround() && getDeltaMovement().lengthSqr() < 1e-8 && tickCount % 10 != 0) return;
        var motion = getDeltaMovement().add(0, -.04, 0);
        move(MoverType.SELF, motion);
        setDeltaMovement(onGround() ? new Vec3(motion.x * .5, 0, motion.z * .5) : motion.scale(.98));
    }
    private boolean isBodyFragment() {
        return hasData(AttachmentTypes.FRAGMENT_PIECES)
                && !pieces().isEmpty() && (pieces().getFirst().bodyPart() >= 0 || pieces().getFirst().source().isPresent());
    }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean shouldBeSaved() { return false; }
    @Override public boolean canBeCollidedWith(@Nullable Entity other) { return false; }
    @Override public boolean hurtServer(@NonNull ServerLevel level, @NonNull DamageSource damage, float amount) { return false; }
    @Override protected void defineSynchedData(SynchedEntityData.@NonNull Builder builder) {}
    @Override protected void readAdditionalSaveData(@NonNull ValueInput input) { loadedFromSave = true; }
    @Override protected void addAdditionalSaveData(@NonNull ValueOutput output) {}
}

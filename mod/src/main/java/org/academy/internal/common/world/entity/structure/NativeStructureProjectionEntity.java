package org.academy.internal.common.world.entity.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ChestLidController;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.academy.api.common.structure.BlockStructureCollision;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.network.syncher.EntityDataSerializers;
import org.academy.internal.common.structure.BlockStructureCollisionRuntime;
import org.academy.internal.common.structure.NativeStructureCollisionBoxes;
import org.academy.internal.common.structure.space.NativeStructureLidTargets;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.structure.space.NativeStructureViewState;
import org.academy.internal.common.sublevel.SubLevelPoseInterpolation;
import org.academy.internal.common.world.entity.EntityTypes;
import org.jspecify.annotations.Nullable;
import java.util.*;
import java.util.function.Consumer;

public final class NativeStructureProjectionEntity extends Entity implements BlockStructureCollision {
    private static final double SHAPE_MERGE_EPSILON = 1.0E-7;
    private static final EntityDataAccessor<NativeStructureViewState> STATE = SynchedEntityData.defineId(
            NativeStructureProjectionEntity.class,
            EntityDataSerializers.NATIVE_STRUCTURE_VIEW_STATE.get());
    private static final EntityDataAccessor<NativeStructureView> VIEW = SynchedEntityData.defineId(
            NativeStructureProjectionEntity.class,
            EntityDataSerializers.NATIVE_STRUCTURE_VIEW.get());
    private static final EntityDataAccessor<NativeStructureLidTargets> LIDS = SynchedEntityData.defineId(
            NativeStructureProjectionEntity.class,
            EntityDataSerializers.NATIVE_STRUCTURE_LID_TARGETS.get());
    private final Map<BlockPos, ChestLidController> clientChestLids = new HashMap<>();
    private Set<BlockPos> clientOpenChests = Set.of();
    private final SubLevelPoseInterpolation clientPose = new SubLevelPoseInterpolation();
    private @Nullable NativeStructureView cachedCollisionView;
    private List<AABB> cachedLocalBoxes = List.of();
    private @Nullable StructurePose cachedPose;
    private List<AABB> cachedWorldBoxes = List.of();
    private boolean clientOnly;

    public NativeStructureProjectionEntity(EntityType<? extends NativeStructureProjectionEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        blocksBuilding = false;
        setNoGravity(true);
    }

    public NativeStructureProjectionEntity(
            ServerLevel host, StructureRef reference, UUID runtimeId, long revision,
            StructurePose pose, NativeStructureView view
    ) {
        this(EntityTypes.NATIVE_STRUCTURE_PROJECTION.get(), host);
        if (!reference.dimension().equals(host.dimension().location())) {
            throw new IllegalArgumentException("Projection must live in its reference's host dimension");
        }
        entityData.set(STATE, new NativeStructureViewState(reference, runtimeId, revision, pose));
        entityData.set(VIEW, Objects.requireNonNull(view, "view"));
        refreshAnchorAndBounds();
    }

    public static Vec3 anchor(StructurePose pose, NativeStructureView view) {
        Objects.requireNonNull(pose, "pose");
        Objects.requireNonNull(view, "view");
        return view.isEmpty() ? pose.worldOrigin() : pose.localToWorldPoint(view.bounds().getCenter());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(STATE, NativeStructureViewState.EMPTY);
        builder.define(VIEW, NativeStructureView.EMPTY);
        builder.define(LIDS, NativeStructureLidTargets.EMPTY);
    }

    public void markClientOnly() {
        if (!level().isClientSide()) throw new IllegalStateException("Client-only projections require a client level");
        clientOnly = true;
    }

    public boolean isClientOnly() {
        return clientOnly;
    }

    public void applyClientSnapshot(NativeStructureView view, StructurePose pose, long revision) {
        if (!level().isClientSide()) throw new IllegalStateException("Client snapshots require a client level");
        var previous = viewState();
        if (clientOnly) clientPose.accept(pose);
        entityData.set(VIEW, Objects.requireNonNull(view, "view"));
        entityData.set(STATE, new NativeStructureViewState(previous.reference(), previous.runtimeId(),
                Math.max(revision, previous.revision()), Objects.requireNonNull(pose, "pose")));
        refreshAnchorAndBounds();
    }

    public void applyClientTeleport(NativeStructureView view, StructurePose pose, long revision) {
        applyClientSnapshot(view, pose, revision);
        if (clientOnly) clientPose.reset(pose);
    }

    public NativeStructureView view() {
        return entityData.get(VIEW);
    }

    public NativeStructureViewState viewState() {
        return entityData.get(STATE);
    }

    public NativeStructureLidTargets openChests() {
        return entityData.get(LIDS);
    }

    public void setOpenChests(Set<BlockPos> positions) {
        requireServerUpdate(viewState().revision());
        var requested = new NativeStructureLidTargets(positions);
        var supported = new HashSet<BlockPos>();
        for (var position : requested.openPositions()) {
            if (NativeStructureView.isSingleChestState(view().getBlockState(position))) supported.add(position);
        }
        entityData.set(LIDS, supported.isEmpty() ? NativeStructureLidTargets.EMPTY
                : new NativeStructureLidTargets(supported));
    }

    public void applyClientChestLids(Set<BlockPos> positions) {
        if (!clientOnly) throw new IllegalStateException("SubLevel lids require a client-only projection");
        clientOpenChests = Set.copyOf(positions);
        updateClientLidTargets();
    }

    public float chestOpenness(BlockPos position, float partialTick) {
        var controller = clientChestLids.get(position);
        return controller == null ? 0 : controller.getOpenness(
                Float.isFinite(partialTick) ? Math.clamp(partialTick, 0.0f, 1.0f) : 1.0f);
    }

    public StructurePose renderPose(float partialTick) {
        var current = viewState().pose();
        if (!clientOnly) return current;
        return clientPose.sample(Float.isFinite(partialTick) ? partialTick : 0.0f);
    }

    public StructurePose advanceClientPose() {
        return clientOnly ? clientPose.advance() : viewState().pose();
    }

    public StructurePose clientContactPose() {
        return clientOnly ? clientPose.current() : viewState().pose();
    }

    public void setView(NativeStructureView view, long revision) {
        requireServerUpdate(revision);
        entityData.set(VIEW, Objects.requireNonNull(view, "view"));
        updateStamp(revision);
    }

    public void updatePose(StructurePose pose, long revision) {
        requireServerUpdate(revision);
        var previous = viewState();
        entityData.set(STATE, new NativeStructureViewState(
                previous.reference(), previous.runtimeId(), revision, Objects.requireNonNull(pose, "pose")));
        refreshAnchorAndBounds();
    }

    public void updateStamp(long revision) {
        requireServerUpdate(revision);
        var previous = viewState();
        entityData.set(STATE, new NativeStructureViewState(
                previous.reference(), previous.runtimeId(), revision, previous.pose()));
    }

    private void requireServerUpdate(long revision) {
        if (!(level() instanceof ServerLevel serverLevel) || !serverLevel.getServer().isSameThread()) {
            throw new IllegalStateException("Projection updates require the owning server thread");
        }
        if (revision < viewState().revision()) {
            throw new IllegalArgumentException("Projection revision cannot move backwards");
        }
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (STATE.equals(accessor) || VIEW.equals(accessor)) {
            refreshAnchorAndBounds();
        }
        if (level().isClientSide() && clientChestLids != null) {
            if (VIEW.equals(accessor)) refreshClientChests();
            else if (LIDS.equals(accessor)) updateClientLidTargets();
        }
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!clientOnly) BlockStructureCollisionRuntime.update(this);
    }

    @Override
    public void tick() {

        setDeltaMovement(Vec3.ZERO);
        if (level().isClientSide()) {
            for (var lid : clientChestLids.values()) lid.tickLid();
        }
    }

    @Override
    public void onRemovedFromLevel() {
        BlockStructureCollisionRuntime.unregister(this);
        clientChestLids.clear();
        super.onRemovedFromLevel();
    }

    private void refreshClientChests() {
        clientChestLids.keySet().removeIf(position -> !NativeStructureView.isSingleChestState(view().getBlockState(position)));
        for (var cell : view().cells()) {
            if (NativeStructureView.isSingleChestState(cell.state())) {
                clientChestLids.computeIfAbsent(cell.position(), ignored -> new ChestLidController());
            }
        }
        updateClientLidTargets();
    }

    private void updateClientLidTargets() {
        var targets = clientOnly ? clientOpenChests : openChests().openPositions();
        clientChestLids.forEach((position, controller) -> controller.shouldBeOpen(targets.contains(position)));
    }

    private void refreshAnchorAndBounds() {

        setPos(anchor(viewState().pose(), view()));
        if (!clientOnly && isAddedToLevel()) BlockStructureCollisionRuntime.update(this);
    }

    @Override
    protected AABB makeBoundingBox() {
        var position = position();
        if (entityData == null || view().isEmpty()) return AABB.ofSize(position, 0.01, 0.01, 0.01);
        if (clientOnly) return NativeStructureCollisionBoxes.transformBox(view().bounds(), viewState().pose());

        return NativeStructureCollisionBoxes.union(worldCollisionBoxes(), position);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return !clientOnly && !isRemoved() && hasCollision();
    }

    public boolean hasCollision() {
        return !clientOnly && !worldCollisionBoxes().isEmpty();
    }

    public List<AABB> worldCollisionBoxes() {
        var state = viewState();
        if (cachedCollisionView != view()) {
            cachedCollisionView = view();
            cachedLocalBoxes = NativeStructureCollisionBoxes.localBoxes(cachedCollisionView);
            cachedPose = null;
        }
        if (state.pose().equals(cachedPose)) return cachedWorldBoxes;
        cachedWorldBoxes = NativeStructureCollisionBoxes.worldBoxes(cachedLocalBoxes, state.pose());
        cachedPose = state.pose();
        return cachedWorldBoxes;
    }

    @Override
    public void collectCollisionShapes(@Nullable AABB bounds, @Nullable Consumer<VoxelShape> output) {
        if (clientOnly || bounds == null || output == null || isRemoved()) return;
        var query = bounds.inflate(SHAPE_MERGE_EPSILON);
        for (var box : worldCollisionBoxes()) {
            if (box.intersects(query)) output.accept(Shapes.create(box));
        }
    }

    @Override
    public boolean supports(@Nullable AABB entityBounds, double tolerance) {
        return !clientOnly && entityBounds != null && NativeStructureCollisionBoxes.supports(
                worldCollisionBoxes(), entityBounds, tolerance);
    }

    public OptionalDouble supportSurfaceY(@Nullable AABB entityBounds, double tolerance) {
        return clientOnly || entityBounds == null ? OptionalDouble.empty()
                : NativeStructureCollisionBoxes.supportSurfaceY(worldCollisionBoxes(), entityBounds, tolerance);
    }

    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}

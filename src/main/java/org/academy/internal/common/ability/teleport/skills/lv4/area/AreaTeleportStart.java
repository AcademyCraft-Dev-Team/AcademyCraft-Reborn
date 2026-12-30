package org.academy.internal.common.ability.teleport.skills.lv4.area;

import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.ability.teleport.TeleportDevices;
import org.academy.internal.common.ability.teleport.area.AreaTeleportState;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.ability.teleport.targeting.TeleportStructures;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureTeleports;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.structure.upgrade.control.TranslationSweep;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.util.ServerHost;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.mixin.common.LevelTicksAccessor;
import org.joml.Quaterniond;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class AreaTeleportStart {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    /**
     * Area Teleport writes a complete snapshot transactionally. Per-cell side effects would drop container
     * contents and detach supported blocks while their neighbors are only partially written.
     */
    private static final int BLOCK_FLAGS = Block.UPDATE_CLIENTS
            | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    private AreaTeleportStart() {
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(RunPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var source = AreaTeleportState.selected(player.getUUID());
            var destination = AreaTeleportState.destination(player.getUUID());
            var policy = ProficiencyPolicy.server(player);
            var transform = AreaTeleportState.transform(player.getUUID());
            var swap = AreaTeleportState.swap(player.getUUID());
            var skill = Skills.AREA_TELEPORT_SELECT.get();
            var milestone = skill.getEffectiveProficiencyMilestone(player);
            var transformed = transform != AreaTeleportState.Transform.IDENTITY;
            var mirrored = transform == AreaTeleportState.Transform.MIRROR_X
                    || transform == AreaTeleportState.Transform.MIRROR_Z;
            if (transformed && (!policy.allowAreaTeleportTransforms()
                    || milestone < 2 || mirrored && milestone < 3)
                    || swap && (!policy.allowAreaTeleportSwap()
                    || milestone < 3)) {
                return;
            }
            var designedAxis = milestone >= 3 ? 40 : milestone == 2 ? 36 : 32;
            var maxAxis = Math.min(designedAxis, policy.maxAreaTeleportAxis());
            if (source == null || destination == null || !source.withinLimit(maxAxis) || !destination.withinLimit(maxAxis)
                    || source.volume() != destination.volume()
                    || !source.dimension().equals(destination.dimension())
                    || !source.dimension().equals(player.level().dimension())) return;
            var level = player.level();
            if (!ServerHost.isServerLevel(level)
                    || !validate(level, player, source, destination, transform, swap)) return;

            var devices = prepareDevices(level, player, source, destination, transform, swap);
            if (devices == null) return;
            skill.executeAreaTeleport(player, (ctx, actualCost) -> {
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_COOP_LINK, 11);
                if (movePrepared(level, player, source, destination, transform, swap,
                        ctx.milestone() >= 2, devices)) {
                    (swap ? SkillSounds.AREA_TELEPORT_SELECT_SWAP : SkillSounds.AREA_TELEPORT_SELECT_MOVE).play(player);
                    AreaTeleportState.clear(player.getUUID());
                    AreaTeleportSelect.Server.sync(player);
                }
            });
        }

        private static boolean validate(ServerLevel level, ServerPlayer player,
                                        AreaTeleportState.Region source,
                                        AreaTeleportState.Region destination,
                                        AreaTeleportState.Transform transform,
                                        boolean swap) {
            if (destination.min().getY() < level.getMinY() || destination.max().getY() >= level.getMaxY()) return false;
            if (regionsOverlap(source, destination)) return false;
            var entityCap = ProficiencyPolicy.server(player).maxBonusEntitiesPerTick();
            var entityCount = level.getEntities(player, source.box(), entity ->
                    !(entity instanceof Player)).size();
            if (swap) {
                entityCount += level.getEntities(player, destination.box(), entity ->
                        !(entity instanceof Player)).size();
            }
            if (entityCount > entityCap) return false;
            var cursor = new BlockPos.MutableBlockPos();
            for (var region : List.of(source, destination)) {
                for (var x = region.min().getX(); x <= region.max().getX(); x++) {
                    for (var y = region.min().getY(); y <= region.max().getY(); y++) {
                        for (var z = region.min().getZ(); z <= region.max().getZ(); z++) {
                            cursor.set(x, y, z);
                            if (!level.isLoaded(cursor)) return false;
                            var state = level.getBlockState(cursor);
                            if (!state.isAir() && !canMove(level, player, cursor, state)) return false;
                            try {
                                if (transformState(state, transform).getBlock() != state.getBlock()) {
                                    return false;
                                }
                            } catch (RuntimeException unsupportedTransform) {
                                return false;
                            }
                        }
                    }
                }
            }
            return true;
        }

        private static boolean regionsOverlap(
                AreaTeleportState.Region first,
                AreaTeleportState.Region second
        ) {
            return first.min().getX() <= second.max().getX()
                    && first.max().getX() >= second.min().getX()
                    && first.min().getY() <= second.max().getY()
                    && first.max().getY() >= second.min().getY()
                    && first.min().getZ() <= second.max().getZ()
                    && first.max().getZ() >= second.min().getZ();
        }

        private static boolean canMove(ServerLevel level, ServerPlayer player,
                                       BlockPos pos, BlockState state) {
            var restricted = player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())
                    || state.getBlock() instanceof GameMasterBlock && !player.canUseGameMasterBlocks();
            var event = new BreakBlockEvent(level, pos.immutable(), state, player);
            event.setCanceled(restricted);
            NeoForge.EVENT_BUS.post(event);
            return !event.isCanceled();
        }

        public static boolean move(ServerLevel level, ServerPlayer player,
                            AreaTeleportState.Region source, AreaTeleportState.Region destination,
                            AreaTeleportState.Transform transform,
                            boolean swap,
                            boolean fallProtection) {
            var devices = prepareDevices(level, player, source, destination, transform, swap);
            return devices != null && movePrepared(level, player, source, destination, transform, swap,
                    fallProtection, devices);
        }

        private static @Nullable TeleportDevices prepareDevices(ServerLevel level, ServerPlayer player,
                AreaTeleportState.Region source, AreaTeleportState.Region destination,
                AreaTeleportState.Transform transform, boolean swap) {
            var devices = new TeleportDevices();
            try {
                collectDevices(devices, level, source, destination, transform, true);
                collectDevices(devices, level, destination, source, transform.inverse(), swap);
                devices.validate();
                return devices;
            } catch (TeleportDevices.Refusal refused) {
                player.sendOverlayMessage(Component.translatable(refused.getMessage()));
                return null;
            }
        }

        private static void collectDevices(TeleportDevices devices, ServerLevel level,
                AreaTeleportState.Region from, AreaTeleportState.Region to,
                AreaTeleportState.Transform transform, boolean moving) {
            for (var pos : BlockPos.betweenClosed(from.min(), from.max())) {
                var state = level.getBlockState(pos);
                if (!state.hasBlockEntity()) continue;
                var entity = level.getBlockEntity(pos);
                if (entity == null) {
                    if (state.getBlock() instanceof MultiBlock) throw TeleportDevices.incomplete();
                    continue;
                }
                devices.include(level, entity, level, moving ? transformBlockPosition(pos, from, to, transform) : null,
                        moving ? transformState(state, transform) : state);
            }
        }

        private static boolean movePrepared(ServerLevel level, ServerPlayer player,
                AreaTeleportState.Region source, AreaTeleportState.Region destination,
                AreaTeleportState.Transform transform, boolean swap, boolean fallProtection, TeleportDevices devices) {
            final List<StructureTeleports.Request> structures;
            final List<StructureTeleports.Request> originalStructures;
            try {
                var forward = new ArrayList<StructureTeleports.Request>();
                var original = new ArrayList<StructureTeleports.Request>();
                collectStructures(level, source, destination, transform, forward, original);
                if (swap) collectStructures(level, destination, source, transform.inverse(), forward, original);
                if (forward.size() > 8) return false;
                structures = List.copyOf(forward);
                originalStructures = List.copyOf(original);
            } catch (IllegalArgumentException unavailable) { return false; }
            var sourceCells = capture(level, source);
            var destinationCells = capture(level, destination);
            var sourceBlockTicks = captureScheduledTicks(level.getBlockTicks(), source);
            var destinationBlockTicks = captureScheduledTicks(level.getBlockTicks(), destination);
            var sourceFluidTicks = captureScheduledTicks(level.getFluidTicks(), source);
            var destinationFluidTicks = captureScheduledTicks(level.getFluidTicks(), destination);
            var sourceEntities = freezeEntities(level, source, player);
            var destinationEntities = swap ? freezeEntities(level, destination, player) : List.<FrozenEntity>of();
            var committed = false;
            var structuresMoved = false;
            try {
                if (swap) write(level, source, transformCells(
                        destinationCells, destination, source, transform.inverse()), devices);
                else fill(level, source, Blocks.AIR.defaultBlockState());
                write(level, destination, transformCells(sourceCells, source, destination, transform), devices);
                devices.commit();
                for (var frozen : sourceEntities) {
                    frozen.relocate(transformPosition(
                                    frozen.position, source, destination, transform),
                            transformYaw(frozen.yRot, transform));
                }
                if (swap) {
                    for (var frozen : destinationEntities) {
                        frozen.relocate(transformPosition(
                                        frozen.position, destination, source, transform.inverse()),
                                transformYaw(frozen.yRot, transform.inverse()));
                    }
                }
                if (!structures.isEmpty()) {
                    if (StructureTeleports.teleportBatch(level, player, structures) != StructureTeleports.Result.TELEPORTED) {
                        throw new IllegalStateException("Physical structures rejected area teleport");
                    }
                    structuresMoved = true;
                }
                reconnectRiding(sourceEntities);
                reconnectRiding(destinationEntities);
                replaceScheduledTicks(level.getBlockTicks(), source, destination, transform,
                        swap, sourceBlockTicks, destinationBlockTicks);
                replaceScheduledTicks(level.getFluidTicks(), source, destination, transform,
                        swap, sourceFluidTicks, destinationFluidTicks);
                updateBoundaries(level, source, destination);
                if (fallProtection) {
                    for (var frozen : sourceEntities) frozen.grantFallProtection(player);
                    for (var frozen : destinationEntities) frozen.grantFallProtection(player);
                }
                committed = true;
                return true;
            } catch (Throwable error) {
                LOGGER.error("Area Teleport transaction rolled back", error);
                write(level, destination, destinationCells, null);
                write(level, source, sourceCells, null);
                devices.rollback();
                sourceEntities.forEach(FrozenEntity::restorePosition);
                destinationEntities.forEach(FrozenEntity::restorePosition);
                if (structuresMoved && StructureTeleports.teleportBatch(level, player, originalStructures)
                        != StructureTeleports.Result.TELEPORTED) {
                    LOGGER.error("Area teleport could not safely restore physical structure positions");
                }
                reconnectRiding(sourceEntities);
                reconnectRiding(destinationEntities);
                restoreScheduledTicks(level.getBlockTicks(), source, destination,
                        sourceBlockTicks, destinationBlockTicks);
                restoreScheduledTicks(level.getFluidTicks(), source, destination,
                        sourceFluidTicks, destinationFluidTicks);
                updateBoundaries(level, source, destination);
                return false;
            } finally {
                sourceEntities.forEach(FrozenEntity::restore);
                destinationEntities.forEach(FrozenEntity::restore);
                if (!committed) {
                    sourceEntities.forEach(FrozenEntity::restorePosition);
                    destinationEntities.forEach(FrozenEntity::restorePosition);
                }
            }
        }

        private static void collectStructures(ServerLevel level, AreaTeleportState.Region source,
                                              AreaTeleportState.Region destination, AreaTeleportState.Transform transform,
                                              List<StructureTeleports.Request> moves,
                                              List<StructureTeleports.Request> originals) {
            for (var body : TeleportStructures.intersecting(level, source.box())) {
                var bounds = body.localBoxes().stream()
                        .map(box -> TranslationSweep.Box.of(box, body.motion().pose()).bounds())
                        .reduce(AABB::minmax).orElseThrow();
                if (!bounds.intersects(source.box())) continue;
                if (bounds.minX < source.box().minX || bounds.maxX > source.box().maxX
                        || bounds.minY < source.box().minY || bounds.maxY > source.box().maxY
                        || bounds.minZ < source.box().minZ || bounds.maxZ > source.box().maxZ) {
                    throw new IllegalArgumentException("Area teleport cannot split a selected physical structure");
                }
                if (transform == AreaTeleportState.Transform.MIRROR_X || transform == AreaTeleportState.Transform.MIRROR_Z) {
                    throw new IllegalArgumentException("A rigid physical structure cannot be mirrored without rewriting contents");
                }
                var center = body.motion().pose().localToWorldPoint(body.motion().localCenterOfMass());
                double angle = switch (transform) {
                    case ROTATE_90 -> -Math.PI / 2;
                    case ROTATE_180 -> Math.PI;
                    case ROTATE_270 -> Math.PI / 2;
                    default -> 0;
                };
                var rotation = new StructurePose(Vec3.ZERO, new Quaterniond().rotationY(angle)
                        .mul(body.motion().pose().rotation()));
                moves.add(new StructureTeleports.Request(body.reference(), body.runtimeId(),
                        transformPosition(center, source, destination, transform), rotation));
                originals.add(new StructureTeleports.Request(body.reference(), body.runtimeId(), center, body.motion().pose()));
            }
        }

        private static Vec3 transformPosition(
                Vec3 position,
                AreaTeleportState.Region source,
                AreaTeleportState.Region destination,
                AreaTeleportState.Transform transform
        ) {
            var relativeX = position.x - source.min().getX();
            var relativeY = position.y - source.min().getY();
            var relativeZ = position.z - source.min().getZ();
            var transformedX = relativeX;
            var transformedZ = relativeZ;
            switch (transform) {
                case ROTATE_90 -> {
                    transformedX = source.sizeZ() - relativeZ;
                    transformedZ = relativeX;
                }
                case ROTATE_180 -> {
                    transformedX = source.sizeX() - relativeX;
                    transformedZ = source.sizeZ() - relativeZ;
                }
                case ROTATE_270 -> {
                    transformedX = relativeZ;
                    transformedZ = source.sizeX() - relativeX;
                }
                case MIRROR_X -> transformedX = source.sizeX() - relativeX;
                case MIRROR_Z -> transformedZ = source.sizeZ() - relativeZ;
                default -> {
                }
            }
            return new Vec3(
                    destination.min().getX() + transformedX,
                    destination.min().getY() + relativeY,
                    destination.min().getZ() + transformedZ
            );
        }

        private static float transformYaw(float yaw, AreaTeleportState.Transform transform) {
            return switch (transform) {
                case ROTATE_90 -> yaw - 90.0f;
                case ROTATE_180 -> yaw + 180.0f;
                case ROTATE_270 -> yaw + 90.0f;
                case MIRROR_X -> -yaw;
                case MIRROR_Z -> 180.0f - yaw;
                default -> yaw;
            };
        }

        private static void reconnectRiding(List<FrozenEntity> entities) {
            var included = new HashSet<Entity>();
            entities.forEach(frozen -> included.add(frozen.entity));
            for (var frozen : entities) {
                if (frozen.vehicle != null && included.contains(frozen.vehicle)) {
                    frozen.entity.startRiding(frozen.vehicle, true, true);
                }
            }
        }

        @SuppressWarnings("unchecked")
        private static <T> List<ScheduledTickSnapshot<T>> captureScheduledTicks(
                LevelTicks<T> ticks,
                AreaTeleportState.Region region
        ) {
            var snapshots = new ArrayList<ScheduledTickSnapshot<T>>();
            var containers = ((LevelTicksAccessor<T>) ticks).academy$getAllContainers();
            for (var container : containers.values()) {
                container.getAll()
                        .filter(tick -> contains(region, tick.pos()))
                        .forEach(tick -> snapshots.add(new ScheduledTickSnapshot<>(
                                tick.type(),
                                tick.pos().immutable(),
                                tick.triggerTick(),
                                tick.priority(),
                                tick.subTickOrder()
                        )));
            }
            return List.copyOf(snapshots);
        }

        private static boolean contains(AreaTeleportState.Region region, BlockPos pos) {
            return pos.getX() >= region.min().getX() && pos.getX() <= region.max().getX()
                    && pos.getY() >= region.min().getY() && pos.getY() <= region.max().getY()
                    && pos.getZ() >= region.min().getZ() && pos.getZ() <= region.max().getZ();
        }

        private static <T> void replaceScheduledTicks(
                LevelTicks<T> ticks,
                AreaTeleportState.Region source,
                AreaTeleportState.Region destination,
                AreaTeleportState.Transform transform,
                boolean swap,
                List<ScheduledTickSnapshot<T>> sourceTicks,
                List<ScheduledTickSnapshot<T>> destinationTicks
        ) {
            clearScheduledTicks(ticks, source, destination);
            for (var tick : sourceTicks) {
                schedule(ticks, tick, transformBlockPosition(
                        tick.position, source, destination, transform));
            }
            if (swap) {
                for (var tick : destinationTicks) {
                    schedule(ticks, tick, transformBlockPosition(
                            tick.position, destination, source, transform.inverse()));
                }
            }
        }

        private static <T> void restoreScheduledTicks(
                LevelTicks<T> ticks,
                AreaTeleportState.Region source,
                AreaTeleportState.Region destination,
                List<ScheduledTickSnapshot<T>> sourceTicks,
                List<ScheduledTickSnapshot<T>> destinationTicks
        ) {
            clearScheduledTicks(ticks, source, destination);
            sourceTicks.forEach(tick -> schedule(ticks, tick, tick.position));
            destinationTicks.forEach(tick -> schedule(ticks, tick, tick.position));
        }

        private static <T> void clearScheduledTicks(
                LevelTicks<T> ticks,
                AreaTeleportState.Region source,
                AreaTeleportState.Region destination
        ) {
            ticks.clearArea(BoundingBox.fromCorners(source.min(), source.max()));
            ticks.clearArea(BoundingBox.fromCorners(destination.min(), destination.max()));
        }

        private static <T> void schedule(
                LevelTicks<T> ticks,
                ScheduledTickSnapshot<T> snapshot,
                BlockPos position
        ) {
            ticks.schedule(new ScheduledTick<>(
                    snapshot.type,
                    position.immutable(),
                    snapshot.triggerTick,
                    snapshot.priority,
                    snapshot.subTickOrder
            ));
        }

        private static BlockPos transformBlockPosition(
                BlockPos position,
                AreaTeleportState.Region source,
                AreaTeleportState.Region destination,
                AreaTeleportState.Transform transform
        ) {
            var x = position.getX() - source.min().getX();
            var y = position.getY() - source.min().getY();
            var z = position.getZ() - source.min().getZ();
            var transformedX = x;
            var transformedZ = z;
            switch (transform) {
                case ROTATE_90 -> {
                    transformedX = source.sizeZ() - 1 - z;
                    transformedZ = x;
                }
                case ROTATE_180 -> {
                    transformedX = source.sizeX() - 1 - x;
                    transformedZ = source.sizeZ() - 1 - z;
                }
                case ROTATE_270 -> {
                    transformedX = z;
                    transformedZ = source.sizeX() - 1 - x;
                }
                case MIRROR_X -> transformedX = source.sizeX() - 1 - x;
                case MIRROR_Z -> transformedZ = source.sizeZ() - 1 - z;
                default -> {
                }
            }
            return destination.min().offset(transformedX, y, transformedZ);
        }

        private static Cell[] transformCells(Cell[] cells,
                                             AreaTeleportState.Region source,
                                             AreaTeleportState.Region destination,
                                             AreaTeleportState.Transform transform) {
            var result = new Cell[cells.length];
            var sourceSizeX = source.sizeX();
            var sourceSizeY = source.sizeY();
            var sourceSizeZ = source.sizeZ();
            for (var x = 0; x < sourceSizeX; x++) {
                for (var y = 0; y < sourceSizeY; y++) {
                    for (var z = 0; z < sourceSizeZ; z++) {
                        var sourceIndex = (x * sourceSizeY + y) * sourceSizeZ + z;
                        var transformedX = x;
                        var transformedZ = z;
                        switch (transform) {
                            case ROTATE_90 -> {
                                transformedX = sourceSizeZ - 1 - z;
                                transformedZ = x;
                            }
                            case ROTATE_180 -> {
                                transformedX = sourceSizeX - 1 - x;
                                transformedZ = sourceSizeZ - 1 - z;
                            }
                            case ROTATE_270 -> {
                                transformedX = z;
                                transformedZ = sourceSizeX - 1 - x;
                            }
                            case MIRROR_X -> transformedX = sourceSizeX - 1 - x;
                            case MIRROR_Z -> transformedZ = sourceSizeZ - 1 - z;
                            default -> {
                            }
                        }
                        var destinationIndex = (transformedX * destination.sizeY() + y)
                                * destination.sizeZ() + transformedZ;
                        var cell = cells[sourceIndex];
                        result[destinationIndex] = new Cell(
                                transformState(cell.state, transform),
                                cell.tag
                        );
                    }
                }
            }
            return result;
        }

        private static BlockState transformState(
                BlockState state,
                AreaTeleportState.Transform transform
        ) {
            return switch (transform) {
                case ROTATE_90 -> state.rotate(Rotation.CLOCKWISE_90);
                case ROTATE_180 -> state.rotate(Rotation.CLOCKWISE_180);
                case ROTATE_270 -> state.rotate(Rotation.COUNTERCLOCKWISE_90);
                case MIRROR_X -> state.mirror(Mirror.FRONT_BACK);
                case MIRROR_Z -> state.mirror(Mirror.LEFT_RIGHT);
                default -> state;
            };
        }

        private static Cell[] capture(ServerLevel level, AreaTeleportState.Region region) {
            var cells = new Cell[(int) region.volume()];
            var cursor = new BlockPos.MutableBlockPos();
            var index = 0;
            for (var x = region.min().getX(); x <= region.max().getX(); x++)
                for (var y = region.min().getY(); y <= region.max().getY(); y++)
                    for (var z = region.min().getZ(); z <= region.max().getZ(); z++) {
                        cursor.set(x, y, z);
                        var entity = level.getBlockEntity(cursor);
                        var tag = entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
                        cells[index++] = new Cell(level.getBlockState(cursor), tag);
                    }
            return cells;
        }

        private static void fill(ServerLevel level, AreaTeleportState.Region region, BlockState state) {
            var cursor = new BlockPos.MutableBlockPos();
            for (var x = region.min().getX(); x <= region.max().getX(); x++)
                for (var y = region.min().getY(); y <= region.max().getY(); y++)
                    for (var z = region.min().getZ(); z <= region.max().getZ(); z++) {
                        cursor.set(x, y, z);
                        level.setBlock(cursor, state, BLOCK_FLAGS);
                    }
        }

        private static void write(ServerLevel level, AreaTeleportState.Region region, Cell[] cells,
                                  @Nullable TeleportDevices devices) {
            var cursor = new BlockPos.MutableBlockPos();
            var index = 0;
            for (var x = region.min().getX(); x <= region.max().getX(); x++)
                for (var y = region.min().getY(); y <= region.max().getY(); y++)
                    for (var z = region.min().getZ(); z <= region.max().getZ(); z++) {
                        cursor.set(x, y, z);
                        var cell = cells[index++];
                        var changed = level.setBlock(cursor, cell.state, BLOCK_FLAGS);
                        if (cell.tag != null) {
                            var entity = BlockEntity.loadStatic(cursor.immutable(), cell.state, cell.tag,
                                    level.registryAccess());
                            if (entity == null) throw new IllegalStateException("Cannot restore block entity at " + cursor);
                            if (devices != null) devices.restore(level, entity);
                            level.setBlockEntity(entity);
                            entity.setChanged();
                            // Identical block states can still exchange different main positions and inventories.
                            if (!changed) level.sendBlockUpdated(entity.getBlockPos(), cell.state, cell.state, Block.UPDATE_CLIENTS);
                        }
                    }
        }

        private static void updateBoundaries(
                ServerLevel level,
                AreaTeleportState.Region... regions
        ) {
            var updated = new HashSet<BlockPos>();
            var cursor = new BlockPos.MutableBlockPos();
            for (var region : regions) {
                for (var x = region.min().getX(); x <= region.max().getX(); x++) {
                    for (var y = region.min().getY(); y <= region.max().getY(); y++) {
                        for (var z = region.min().getZ(); z <= region.max().getZ(); z++) {
                            if (x != region.min().getX() && x != region.max().getX()
                                    && y != region.min().getY() && y != region.max().getY()
                                    && z != region.min().getZ() && z != region.max().getZ()) continue;
                            notifyBoundary(level, updated, cursor.set(x, y, z).immutable());
                        }
                    }
                }
            }
        }

        private static void notifyBoundary(ServerLevel level, Set<BlockPos> updated, BlockPos position) {
            if (updated.add(position)) {
                level.updateNeighborsAt(position, level.getBlockState(position).getBlock());
            }
            for (var direction : Direction.values()) {
                var adjacent = position.relative(direction);
                if (updated.add(adjacent) && level.isLoaded(adjacent)) {
                    level.updateNeighborsAt(adjacent, level.getBlockState(adjacent).getBlock());
                }
            }
        }

        private static List<FrozenEntity> freezeEntities(ServerLevel level, AreaTeleportState.Region source,
                                                         ServerPlayer player) {
            var result = new ArrayList<FrozenEntity>();
            for (var entity : level.getEntities(player, source.box(), entity -> !(entity instanceof Player))) {
                var frozen = new FrozenEntity(entity);
                result.add(frozen);
            }
            var included = new HashSet<Entity>();
            result.forEach(frozen -> included.add(frozen.entity));
            result.forEach(frozen -> frozen.freeze(included));
            return result;
        }
    }

    private record Cell(BlockState state, @Nullable CompoundTag tag) {
    }

    private record ScheduledTickSnapshot<T>(
            T type,
            BlockPos position,
            long triggerTick,
            TickPriority priority,
            long subTickOrder
    ) {
    }

    private static final class FrozenEntity {
        private final Entity entity;
        private final Vec3 position;
        private final float yRot;
        private final float xRot;
        private final @Nullable Entity vehicle;
        private final boolean noGravity;
        private final boolean noAi;

        private FrozenEntity(Entity entity) {
            this.entity = entity;
            position = entity.position();
            yRot = entity.getYRot();
            xRot = entity.getXRot();
            vehicle = entity.getVehicle();
            noGravity = entity.isNoGravity();
            noAi = entity instanceof Mob mob && mob.isNoAi();
        }

        private void freeze(Set<Entity> included) {
            if (vehicle != null && included.contains(vehicle)) entity.stopRiding();
            entity.setNoGravity(true);
            entity.setDeltaMovement(Vec3.ZERO);
            if (entity instanceof Mob mob) mob.setNoAi(true);
        }

        private void relocate(Vec3 destination, float destinationYaw) {
            if (!TeleportSync.teleportInstantly(entity, destination)) {
                throw new IllegalStateException("Entity rejected area teleport: " + entity.getStringUUID());
            }
            entity.setYRot(destinationYaw);
            entity.setXRot(xRot);
            entity.setYHeadRot(destinationYaw);
            entity.resetFallDistance();
        }

        private void restorePosition() {
            TeleportSync.teleportInstantly(entity, position);
            entity.setYRot(yRot);
            entity.setXRot(xRot);
            entity.setYHeadRot(yRot);
            entity.resetFallDistance();
        }

        private void grantFallProtection(ServerPlayer player) {
            if (entity instanceof LivingEntity) {
                TimedSkillEffectRuntime.put(
                        player,
                        entity.getUUID(),
                        Skills.AREA_TELEPORT_SELECT.get(),
                        "fall_protection",
                        40,
                        1.0f
                );
            }
        }

        private void restore() {
            entity.setNoGravity(noGravity);
            if (entity instanceof Mob mob) mob.setNoAi(noAi);
            entity.setDeltaMovement(Vec3.ZERO);
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class RunPacket extends Packet<ServerGamePacketListenerImpl, RunPacket> {
        public static final RunPacket INSTANCE = new RunPacket();
        public static final StreamCodec<ByteBuf, RunPacket> CODEC = StreamCodec.unit(INSTANCE);

        private RunPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, RunPacket> getPacketType() {
            return PacketTypes.AREA_TELEPORT_START_RUN.get();
        }
    }
}

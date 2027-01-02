package org.academy.internal.common.structure.space;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NbtAccounter;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;
import java.util.function.UnaryOperator;

public final class NativeStructureView implements BlockGetter, ErodedBlocks.View {
    public static final int MAX_CELLS = 4_096;
    public static final int MIN_Y = -64;
    public static final int HEIGHT = 384;
    public static final int HORIZONTAL_RADIUS = 512;
    public static final NativeStructureView EMPTY = new NativeStructureView(List.of(), false);
    public static final StreamCodec<RegistryFriendlyByteBuf, NativeStructureView> STREAM_CODEC =
            StreamCodec.of(NativeStructureView::encode, NativeStructureView::decode);
    private static final int WIDE_COORDINATES = 65_536;
    private static final int HAS_EROSION = 1 << 15;
    private static final StreamCodec<ByteBuf, MaterialGrid> GRID = ByteBufCodecs.fromCodec(MaterialGrid.CODEC, NbtAccounter::defaultQuota);
    private static final Comparator<Cell> CELL_ORDER = Comparator
            .comparingInt((Cell cell) -> cell.position().getY())
            .thenComparingInt(cell -> cell.position().getX())
            .thenComparingInt(cell -> cell.position().getZ());
    private final List<Cell> cells;
    private final Map<BlockPos, BlockState> states;
    private final Map<BlockPos, ErodedBlocks.Cell> erosion;
    private final AABB bounds;
    private final boolean solid;

    public NativeStructureView(List<Cell> cells) {
        this(cells, false);
    }

    public NativeStructureView(List<Cell> cells, boolean solid) {
        this(cells, solid, Map.of());
    }

    public NativeStructureView(List<Cell> cells, boolean solid, Map<BlockPos, ErodedBlocks.Cell> erosion) {
        Objects.requireNonNull(cells, "cells");
        if (cells.size() > MAX_CELLS) {
            throw new IllegalArgumentException("A native view can contain at most " + MAX_CELLS + " cells");
        }
        var copy = new ArrayList<Cell>(cells.size());
        var stateCopy = new HashMap<BlockPos, BlockState>(cells.size());
        AABB accumulated = null;
        for (var cell : cells) {
            Objects.requireNonNull(cell, "cell");
            if (stateCopy.putIfAbsent(cell.position(), cell.state()) != null) {
                throw new IllegalArgumentException("Duplicate native view cell " + cell.position());
            }
            copy.add(cell);
            var position = cell.position();
            var cellBounds = new AABB(position.getX(), position.getY(), position.getZ(),
                    position.getX() + 1, position.getY() + 1, position.getZ() + 1);
            accumulated = accumulated == null ? cellBounds : accumulated.minmax(cellBounds);
        }
        copy.sort(CELL_ORDER);
        this.cells = List.copyOf(copy);
        states = Map.copyOf(stateCopy);
        bounds = accumulated == null ? new AABB(0, 0, 0, 0, 0, 0) : accumulated;
        this.erosion = Map.copyOf(erosion);
        this.erosion.forEach((position, cell) -> {
            if (states.get(position) != cell.state() || cell.solid().count() == 0)
                throw new IllegalArgumentException("Invalid eroded structure cell " + position);
        });
        this.solid = solid && erosion.isEmpty();
    }

    public static int cellCount(int encoded) {
        int size = encoded & ~HAS_EROSION;
        if (size < 0 || size > MAX_CELLS || size == 0 && encoded != 0)
            throw new DecoderException("Invalid structure cell count");
        return size;
    }

    public static NativeStructureView readView(ByteBuf buffer, int encoded, List<Cell> cells, boolean solid) {
        if (cells.size() != cellCount(encoded)) throw new DecoderException("Invalid structure size");
        if (encoded == 0) return EMPTY;
        if ((encoded & HAS_EROSION) == 0) return new NativeStructureView(cells, solid);
        int count = buffer.readUnsignedShort();
        if (count == 0 || count > cells.size() || solid) throw new DecoderException("Invalid structure erosion count");
        var erosion = new HashMap<BlockPos, ErodedBlocks.Cell>();
        int last = -1;
        for (int i = 0; i < count; i++) {
            int index = buffer.readUnsignedShort();
            if (index <= last || index >= cells.size()) throw new DecoderException("Invalid eroded cell index");
            last = index;
            var cell = cells.get(index);
            var grid = GRID.decode(buffer);
            var original = BeamErosion.original(cell.state());
            if (!BeamErosion.hasMaterialModel(cell.state()) || grid.count() == 0 || grid.subtract(original).count() != 0)
                throw new DecoderException("Invalid structure material");
            erosion.put(cell.position(), new ErodedBlocks.Cell(cell.state(), grid, original.count() - grid.count()));
        }
        return new NativeStructureView(cells, false, erosion);
    }

    public static boolean isSupportedState(BlockState state) {
        Objects.requireNonNull(state, "state");
        if (state.getBlock() instanceof StructureBlockData.MovableBlock) return state.getFluidState().isEmpty();
        if (state.isAir() || state.getRenderShape() != RenderShape.MODEL
                || !state.getFluidState().isEmpty()) return false;
        if (!state.hasBlockEntity()) return true;
        var block = state.getBlock();
        return isSingleChestState(state)
                || block == Blocks.FURNACE || block == Blocks.BLAST_FURNACE || block == Blocks.SMOKER
                || block == Blocks.HOPPER || block == Blocks.DISPENSER || block == Blocks.DROPPER
                || block == Blocks.BARREL;
    }

    public static boolean isSingleChestState(BlockState state) {
        Objects.requireNonNull(state, "state");
        return (state.getBlock() == Blocks.CHEST || state.getBlock() == Blocks.TRAPPED_CHEST)
                && state.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                && state.getFluidState().isEmpty();
    }

    private static void encode(RegistryFriendlyByteBuf buffer, NativeStructureView view) {
        boolean wide = view.cells.stream().anyMatch(cell -> cell.position().getX() < -128 || cell.position().getX() > 127
                || cell.position().getZ() < -128 || cell.position().getZ() > 127);

        if (wide) buffer.writeVarInt(WIDE_COORDINATES);
        buffer.writeVarInt(view.encodedSize());
        if (!view.cells.isEmpty()) buffer.writeBoolean(view.solid);
        for (var cell : view.cells) {
            if (wide) buffer.writeShort(cell.position().getX());
            else buffer.writeByte(cell.position().getX());
            buffer.writeShort(cell.position().getY());
            if (wide) buffer.writeShort(cell.position().getZ());
            else buffer.writeByte(cell.position().getZ());
            buffer.writeVarInt(Block.getId(cell.state()));
        }
        view.writeErosion(buffer);
    }

    private static NativeStructureView decode(RegistryFriendlyByteBuf buffer) {
        var size = buffer.readVarInt();
        boolean wide = size == WIDE_COORDINATES;
        if (wide) size = buffer.readVarInt();
        int encoded = size;
        size = cellCount(encoded);
        if (size == 0) return EMPTY;
        var solid = buffer.readBoolean();
        var cells = new ArrayList<Cell>(size);
        try {
            for (var index = 0; index < size; index++) {
                var position = new BlockPos(wide ? buffer.readShort() : buffer.readByte(), buffer.readShort(),
                        wide ? buffer.readShort() : buffer.readByte());
                var stateId = buffer.readVarInt();
                var state = Block.BLOCK_STATE_REGISTRY.byId(stateId);
                if (state == null) throw new DecoderException("Unknown block state " + stateId);
                cells.add(new Cell(position, state));
            }
            return readView(buffer, encoded, cells, solid);
        } catch (IllegalArgumentException failure) {
            throw new DecoderException("Invalid native structure view", failure);
        }
    }

    @Override
    public ErodedBlocks.@Nullable Cell erosionAt(BlockPos position) {
        return erosion.get(position);
    }

    public int encodedSize() {
        return cells.size() | (erosion.isEmpty() ? 0 : HAS_EROSION);
    }

    public void writeErosion(ByteBuf buffer) {
        if (erosion.isEmpty()) return;
        buffer.writeShort(erosion.size());
        for (int index = 0; index < cells.size(); index++) {
            var cell = erosion.get(cells.get(index).position());
            if (cell == null) continue;
            buffer.writeShort(index);
            GRID.encode(buffer, cell.solid());
        }
    }

    public List<Cell> cells() {
        return cells;
    }

    public boolean isEmpty() {
        return cells.isEmpty();
    }

    public AABB bounds() {
        return bounds;
    }

    public boolean intersectsRay(Vec3 from, Vec3 to) {
        return !isEmpty() && Math.max(from.x, to.x) >= bounds.minX && Math.min(from.x, to.x) <= bounds.maxX
                && Math.max(from.y, to.y) >= bounds.minY && Math.min(from.y, to.y) <= bounds.maxY
                && Math.max(from.z, to.z) >= bounds.minZ && Math.min(from.z, to.z) <= bounds.maxZ;
    }

    public NativeStructureView withStates(Set<BlockPos> changed, Function<BlockPos, BlockState> read) {
        var updated = new ArrayList<Cell>(cells.size());
        for (var cell : cells) {
            var pos = cell.position();
            updated.add(changed.contains(pos) ? new Cell(pos, read.apply(pos)) : cell);
        }
        return new NativeStructureView(updated, solid, erosion);
    }

    public boolean solid() {
        return solid;
    }

    public NativeStructureView modelsFor(ServerLevel storage, UnaryOperator<BlockPos> storagePosition, Optional<UUID> observer) {
        if (cells.stream().noneMatch(cell -> cell.state().getRenderShape() == RenderShape.INVISIBLE)) return this;
        var visible = new ArrayList<Cell>(cells.size());
        for (var cell : cells) {
            var state = cell.state();
            if (state.getRenderShape() != RenderShape.INVISIBLE
                    || !(state.getBlock() instanceof StructureBlockData.MovableBlock block)) {
                visible.add(cell);
                continue;
            }
            var entity = storage.getBlockEntity(storagePosition.apply(cell.position()));
            if (entity == null || !entity.getType().isValid(state)) continue;
            block.structureModel(state, entity.saveWithFullMetadata(storage.registryAccess()), observer)
                    .filter(NativeStructureView::isSupportedState)
                    .ifPresent(model -> visible.add(new Cell(cell.position(), model)));
        }
        return visible.isEmpty() ? EMPTY : new NativeStructureView(visible, false, erosion);
    }

    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos position) {
        return null;
    }

    @Override
    public BlockState getBlockState(BlockPos position) {
        return states.getOrDefault(position, Blocks.AIR.defaultBlockState());
    }

    @Override
    public FluidState getFluidState(BlockPos position) {
        return Fluids.EMPTY.defaultFluidState();
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public int getMinY() {
        return MIN_Y;
    }

    public record Cell(BlockPos position, BlockState state) {
        public Cell {
            position = Objects.requireNonNull(position, "position").immutable();
            Objects.requireNonNull(state, "state");
            if (position.getX() < -HORIZONTAL_RADIUS || position.getX() >= HORIZONTAL_RADIUS
                    || position.getZ() < -HORIZONTAL_RADIUS || position.getZ() >= HORIZONTAL_RADIUS
                    || position.getY() < MIN_Y || position.getY() >= MIN_Y + HEIGHT) {
                throw new IllegalArgumentException("Native view cell is outside its storage domain");
            }
            if (!isSupportedState(state)) {
                throw new IllegalArgumentException("Native views require non-fluid state-only models and an audited block entity type");
            }
        }
    }
}

package org.academy.internal.common.erosion;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.attachment.AttachmentSyncHandler;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.api.common.structure.SavedBlockState;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public final class ErodedBlocks {
    public static final int REPAIR_DELAY = 5 * 60 * 20;
    public static final AttachmentSyncHandler<ChunkData> SYNC = new AttachmentSyncHandler<>() {
        private final StreamCodec<RegistryFriendlyByteBuf, Cell> codec = ByteBufCodecs.fromCodecWithRegistries(Cell.CODEC);

        @Override
        public void write(RegistryFriendlyByteBuf buf, ChunkData data, boolean initial) {
            buf.writeBoolean(initial);
            if (initial) {
                buf.writeVarInt(data.cells.size());
                data.cells.forEach((key, cell) -> {
                    buf.writeLong(key);
                    codec.encode(buf, cell);
                });
            } else if (!data.retimed.isEmpty()) {
                buf.writeVarInt(data.retimed.size());
                data.retimed.forEach((pos, tick) -> {
                    buf.writeLong(pos);
                    buf.writeByte(2);
                    buf.writeVarLong(tick);
                });
            } else {
                buf.writeVarInt(1);
                buf.writeLong(data.lastChange);
                var cell = data.cells.get(data.lastChange);
                buf.writeByte(cell == null ? 0 : 1);
                if (cell != null) codec.encode(buf, cell);
            }
        }

        @Override
        public ChunkData read(IAttachmentHolder holder, RegistryFriendlyByteBuf buf, @Nullable ChunkData previous) {
            boolean initial = buf.readBoolean();
            var cells = initial || previous == null ? new HashMap<Long, Cell>() : new HashMap<>(previous.cells);
            int size = buf.readVarInt();
            for (int i = 0; i < size; i++) {
                long pos = buf.readLong();
                boolean rebuild = true;
                int change = initial ? 1 : buf.readUnsignedByte();
                if (change == 2) {
                    long tick = buf.readVarLong();
                    var old = cells.get(pos);
                    if (old != null) {
                        var heat = old.solid.heat();
                        cells.put(pos, old.carve(old.solid.withHeat(heat.retime(tick))));
                        rebuild = tick - heat.lastTick() >= MaterialHeat.HOLD;
                    }
                } else if (change == 1) cells.put(pos, codec.decode(buf));
                else cells.remove(pos);
                if (rebuild && holder instanceof LevelChunk chunk) {
                    var p = BlockPos.of(pos);
                    var level = chunk.getLevel();
                    var state = chunk.getBlockState(p);
                    level.sendBlockUpdated(p, state, state, 8);
                }
            }
            return new ChunkData(Collections.unmodifiableMap(cells), 0);
        }
    };

    private ErodedBlocks() {
    }

    public static @Nullable Cell at(BlockGetter view, BlockPos pos) {
        if (view instanceof View projected) return projected.erosionAt(pos);
        LevelChunk chunk;
        if (view instanceof Level level) chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        else if (view instanceof LevelChunk local && local.getPos().x() == pos.getX() >> 4
                && local.getPos().z() == pos.getZ() >> 4) chunk = local;
        else return null;
        if (chunk == null || !chunk.hasData(AttachmentTypes.ERODED_CELLS)) return null;
        return chunk.getData(AttachmentTypes.ERODED_CELLS).cells.get(pos.asLong());
    }

    public static void put(ServerLevel level, BlockPos pos, @Nullable Cell cell) {
        var chunk = level.getChunkAt(pos);
        var cells = new HashMap<>(chunk.getData(AttachmentTypes.ERODED_CELLS).cells);
        if (cell != null) cell = cell.dated(level.getGameTime());
        var previous = cell == null ? cells.remove(pos.asLong()) : cells.put(pos.asLong(), cell);
        ErosionRecovery.track(level, pos.asLong(), previous, cell);
        boolean retimed = previous != null && cell != null && previous.state == cell.state
                && previous.solid.sameOccupancy(cell.solid) && previous.solid.heat().onlyRetimed(cell.solid.heat());
        chunk.setData(AttachmentTypes.ERODED_CELLS, new ChunkData(Collections.unmodifiableMap(cells), pos.asLong(),
                retimed ? Map.of(pos.asLong(), cell.solid.heat().lastTick()) : Map.of()));
        chunk.markUnsaved();
    }

    public static void changed(LevelChunk chunk, BlockPos pos, BlockState after) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || !chunk.hasData(AttachmentTypes.ERODED_CELLS)) return;
        var old = chunk.getData(AttachmentTypes.ERODED_CELLS).cells.get(pos.asLong());
        if (old == null || old.state == after) return;
        var next = old.onStateChange(after);
        put(level, pos, next);
        if (next != null && next.solid.count() == 0 && chunk.getBlockState(pos) == after)
            level.setBlock(pos, after.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
    }

    public interface View {
        @Nullable Cell erosionAt(BlockPos position);
    }

    public record Cell(BlockState state, MaterialGrid solid, int melted, MaterialGrid hiddenMissing,
                       int referenceVolume,
                       long repairAt) {
        public static final Codec<Cell> CODEC = RecordCodecBuilder.create(i -> i.group(
                SavedBlockState.CODEC.fieldOf("state").forGetter(Cell::state),
                MaterialGrid.CODEC.fieldOf("solid").forGetter(Cell::solid),
                Codec.intRange(0, MaterialGrid.VOLUME).fieldOf("melted").forGetter(Cell::melted),
                MaterialGrid.CODEC.optionalFieldOf("hidden_missing", MaterialGrid.EMPTY).forGetter(Cell::hiddenMissing),
                Codec.intRange(0, MaterialGrid.VOLUME).optionalFieldOf("reference_volume", 0).forGetter(Cell::referenceVolume),
                Codec.LONG.optionalFieldOf("repair_at", -1L).forGetter(Cell::repairAt)
        ).apply(i, Cell::new));

        public Cell(BlockState state, MaterialGrid solid, int melted) {
            this(state, solid, melted, MaterialGrid.EMPTY, 0, -1);
        }

        public Cell carve(MaterialGrid remaining) {
            return new Cell(state, remaining, melted + solid.count() - remaining.count(), hiddenMissing, referenceVolume,
                    remaining.heat().lastTick() + REPAIR_DELAY + 1);
        }

        Cell detach(MaterialGrid piece) {
            return new Cell(state, solid.subtract(piece).withHeat(solid.heat()), melted, hiddenMissing, referenceVolume, repairAt);
        }

        Cell dated(long now) {
            if (repairAt >= 0) return this;
            long last = solid.heat().lastTick();
            return new Cell(state, solid, melted, hiddenMissing, referenceVolume, (last >= 0 ? last : now) + REPAIR_DELAY + 1);
        }

        private int originalVolume() {
            return referenceVolume == 0 ? BeamErosion.original(state).count() : referenceVolume;
        }

        public boolean collapses() {
            return melted * 5 >= originalVolume() * 4;
        }

        private @Nullable Cell onStateChange(BlockState after) {
            if (state.getBlock() != after.getBlock()) return null;
            if (BeamErosion.standardStair(state)) {
                var oldShape = BeamErosion.original(state);
                var newShape = BeamErosion.original(after);
                if (oldShape == newShape)
                    return new Cell(after, solid, melted, hiddenMissing, referenceVolume, repairAt);
                var missing = oldShape.subtract(solid).union(hiddenMissing);
                var hidden = missing.subtract(newShape);
                return new Cell(after, newShape.subtract(missing).withHeat(solid.heat()), melted,
                        hidden.count() == 0 ? MaterialGrid.EMPTY : hidden, originalVolume(), repairAt);
            }
            if (!BeamErosion.standardSlab(state)) return null;
            var from = state.getValue(SlabBlock.TYPE);
            var to = after.getValue(SlabBlock.TYPE);
            if (from == to) return new Cell(after, solid, melted, hiddenMissing, referenceVolume, repairAt);
            if (to != SlabType.DOUBLE) return null;
            var missing = BeamErosion.original(state).subtract(solid);
            return new Cell(after, MaterialGrid.FULL.subtract(missing).withHeat(solid.heat()), melted, MaterialGrid.EMPTY, 0, repairAt);
        }
    }

    public record ChunkData(Map<Long, Cell> cells, long lastChange, Map<Long, Long> retimed) {
        public static final Codec<ChunkData> CODEC = Codec.unboundedMap(Codec.STRING.xmap(Long::parseLong, Object::toString),
                Cell.CODEC).xmap(map -> new ChunkData(Map.copyOf(map), 0), ChunkData::cells);
        public static final ChunkData EMPTY = new ChunkData(Map.of(), 0);
        public ChunkData(Map<Long, Cell> cells, long lastChange) {
            this(cells, lastChange, Map.of());
        }
    }

    public static final class Reheated {
        private final Map<LevelChunk, Map<Long, BeamErosion.Edit>> chunks = new HashMap<>();

        public boolean collect(ServerLevel level, BlockPos pos, BeamErosion.Edit edit) {
            var old = edit.previous();
            var next = edit.next();
            if (old == null || !old.solid.sameOccupancy(next.solid) || !old.solid.heat().onlyRetimed(next.solid.heat()))
                return false;
            chunks.computeIfAbsent(level.getChunkAt(pos), ignored -> new HashMap<>()).put(pos.asLong(), edit);
            return true;
        }

        public void flush(ServerLevel level) {
            chunks.forEach((chunk, edits) -> {
                if (level.getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) != chunk) return;
                var cells = new HashMap<>(chunk.getData(AttachmentTypes.ERODED_CELLS).cells);
                var times = new HashMap<Long, Long>();
                edits.forEach((pos, edit) -> {
                    if (cells.get(pos) != edit.previous()) return;
                    cells.put(pos, edit.next());
                    ErosionRecovery.track(level, pos, edit.previous(), edit.next());
                    times.put(pos, edit.next().solid.heat().lastTick());
                });
                if (!times.isEmpty()) {
                    chunk.setData(AttachmentTypes.ERODED_CELLS, new ChunkData(Collections.unmodifiableMap(cells), 0, Collections.unmodifiableMap(times)));
                    chunk.markUnsaved();
                }
            });
        }
    }
}

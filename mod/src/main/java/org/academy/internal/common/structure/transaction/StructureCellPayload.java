package org.academy.internal.common.structure.transaction;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.academy.api.common.structure.SavedBlockState;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.structure.BlockStructureTransferState;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

public final class StructureCellPayload {
    private StructureCellPayload() {
    }

    public static boolean container(BlockState state) {
        return inventoryContainer(state) || state.getBlock() instanceof StructureBlockData.MovableBlock;
    }

    public static boolean inventoryContainer(BlockState state) {
        return state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST) || state.is(Blocks.BARREL);
    }

    public static @Nullable String rejection(ServerLevel level, BlockPos pos, BlockState state, @Nullable BlockEntity entity) {
        if (state.hasBlockEntity() || entity != null) {
            if (!container(state)) return "block_entity_not_supported";
            if (entity == null || !entity.getType().isValid(state)) return "block_entity_missing_or_invalid";
            if (entity instanceof ChestBlockEntity
                    && ChestBlockEntity.getOpenCount(level, pos) > 0
                    || state.is(Blocks.BARREL) && state.getValue(BlockStateProperties.OPEN)) return "container_in_use";
        }
        boolean scheduledTick = level.getBlockTicks().hasScheduledTick(pos, state.getBlock());
        if (scheduledTick && state.getBlock() instanceof StructureBlockData.MovableBlock)
            return "scheduled_tick_pending";
        return classifyAdmission(state.hasBlockEntity() || entity != null, container(state),
                state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED),
                !state.getFluidState().isEmpty(), scheduledTick, state.getDestroySpeed(level, pos));
    }

    static @Nullable String classifyAdmission(boolean entity, boolean supportedContainer, boolean waterlogged,
                                              boolean fluid, boolean scheduledTick, float hardness) {
        if (entity && !supportedContainer) return "block_entity_not_supported";
        if (fluid && !waterlogged) return "fluid_not_supported";

        if (scheduledTick && !supportedContainer) return "scheduled_tick_pending";
        return hardness < 0 ? "unbreakable" : null;
    }

    public static boolean completePairs(ServerLevel level, Collection<BlockPos> positions) {
        var selected = new HashSet<>(positions);
        for (var pos : positions) {
            if (!level.isLoaded(pos)) return false;
            var state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE)
                continue;
            var other = pos.relative(ChestBlock.getConnectedDirection(state));
            if (!selected.contains(other) || !level.isLoaded(other)) return false;
            var partner = level.getBlockState(other);
            if (!partner.is(state.getBlock()) || partner.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                    || partner.getValue(ChestBlock.TYPE) == state.getValue(ChestBlock.TYPE)
                    || partner.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)
                    || !other.relative(ChestBlock.getConnectedDirection(partner)).equals(pos)) return false;
        }
        return true;
    }

    public static StructureBlockData normalize(StructureBlockData data) {
        var tag = data.blockEntityData();
        if (tag != null) {
            tag.putInt("x", 0);
            tag.putInt("y", 0);
            tag.putInt("z", 0);
        }
        return new StructureBlockData(data.state(), tag, data.erosion());
    }

    public static StructureBlockData read(ServerLevel level, BlockPos pos) {
        var data = readBlock(level, pos);
        var cell = ErodedBlocks.at(level, pos);
        return cell == null || cell.state() != data.state() ? data
                : new StructureBlockData(data.state(), data.blockEntityData(), Optional.of(encodeErosion(cell)));
    }

    public static StructureBlockData readBlock(ServerLevel level, BlockPos pos) {
        var entity = level.getBlockEntity(pos);
        return normalize(new StructureBlockData(level.getBlockState(pos), entity == null ? null : entity.saveWithFullMetadata(level.registryAccess())));
    }

    private static CompoundTag encodeErosion(ErodedBlocks.Cell cell) {
        return (CompoundTag) ErodedBlocks.Cell.CODEC.encodeStart(NbtOps.INSTANCE, cell).getOrThrow();
    }

    private static ErodedBlocks.Cell decodeErosion(CompoundTag tag, BlockState state) {
        var cell = ErodedBlocks.Cell.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        if (cell.state() != state || cell.solid().count() == 0)
            throw new IllegalArgumentException("Mismatched structure material");
        return cell;
    }

    public static StructureBlockData rotate(StructureBlockData data, Rotation rotation) {
        if (rotation == Rotation.NONE) return data;
        var state = data.state().rotate(rotation);
        return new StructureBlockData(state, data.blockEntityData(), data.erosion().map(tag -> {
            var cell = decodeErosion(tag, data.state());
            return encodeErosion(new ErodedBlocks.Cell(state, cell.solid().rotate(rotation), cell.melted(),
                    cell.hiddenMissing().rotate(rotation), cell.referenceVolume(), cell.repairAt()));
        }));
    }

    public static CompoundTag encode(ServerLevel level, StructureBlockData data) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        output.store("state", BlockState.CODEC, data.state());
        var result = output.buildResult();
        var entity = normalize(data).blockEntityData();
        if (entity != null) result.put("block_entity", entity);
        data.erosion().ifPresent(tag -> result.put("erosion", tag));
        return result;
    }

    public static StructureBlockData decode(ServerLevel level, CompoundTag tag) {
        var input = TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag);
        var state = input.read("state", SavedBlockState.CODEC).orElseThrow();
        var entity = tag.getCompound("block_entity").orElse(null);
        if (state.hasBlockEntity() == (entity == null))
            throw new IllegalStateException("Incomplete block entity transfer image");
        return normalize(new StructureBlockData(state, entity, tag.getCompound("erosion")));
    }

    public static void write(ServerLevel level, BlockPos pos, StructureBlockData data, int flags) {
        var erosion = data.erosion().map(tag -> decodeErosion(tag, data.state()));
        PayloadIsolation.write(level, pos, () -> {
            BlockStructureTransferState.write(level, pos, data.state(), data.blockEntityData(), flags);
            if (erosion.isPresent() || ErodedBlocks.at(level, pos) != null)
                ErodedBlocks.put(level, pos, erosion.orElse(null));
        });
        if (!read(level, pos).equals(normalize(data)))
            throw new IllegalStateException("Payload write mismatch at " + pos);
    }

    static boolean restoreMaterial(ServerLevel level, BlockPos pos, StructureBlockData data) {
        var actual = read(level, pos);
        if (actual.equals(data)) return true;
        if (actual.state() != data.state() || actual.erosion().isPresent() || data.erosion().isEmpty()) return false;
        ErodedBlocks.put(level, pos, decodeErosion(data.erosion().orElseThrow(), data.state()));
        return read(level, pos).equals(data);
    }

    public static String digest(StructureBlockData data) {
        var entity = digestEntity(data.blockEntityData());
        return data.erosion().map(tag -> entity + ":" + digestEntity(tag)).orElse(entity);
    }

    static String digestEntity(@Nullable CompoundTag entity) {
        var tag = entity == null ? null : entity.copy();
        if (tag == null) return "";
        tag.putInt("x", 0);
        tag.putInt("y", 0);
        tag.putInt("z", 0);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical(tag).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String canonical(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            var out = new StringBuilder("{");
            var entries = compound.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
            for (var entry : entries) {
                var key = entry.getKey();
                out.append(key.length()).append(':').append(key).append(canonical(entry.getValue()));
            }
            return out.append('}').toString();
        }
        if (tag instanceof ListTag list) {
            var out = new StringBuilder("[");
            for (var item : list) out.append(canonical(item)).append(';');
            return out.append(']').toString();
        }
        return tag.getId() + ":" + tag;
    }
}

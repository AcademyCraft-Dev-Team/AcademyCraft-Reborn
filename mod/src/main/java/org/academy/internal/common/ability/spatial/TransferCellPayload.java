package org.academy.internal.common.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.academy.api.common.structure.SavedBlockState;
import org.academy.api.server.ability.spatial.TransferBlockData;
import org.academy.internal.common.structure.transaction.StructureCellPayload;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;

public final class TransferCellPayload {
    private TransferCellPayload() {
    }

    public static boolean container(BlockState state) {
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
        return classifyAdmission(state.hasBlockEntity() || entity != null, container(state),
                state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED),
                !state.getFluidState().isEmpty(), level.getBlockTicks().hasScheduledTick(pos, state.getBlock()), state.getDestroySpeed(level, pos));
    }

    static @Nullable String classifyAdmission(boolean entity, boolean supportedContainer, boolean waterlogged,
                                              boolean fluid, boolean scheduledTick, float hardness) {
        if (entity && !supportedContainer) return "block_entity_not_supported";
        if (fluid && !waterlogged) return "fluid_not_supported";

        if (scheduledTick && !supportedContainer) return "scheduled_tick_pending";
        return hardness < 0 ? "unbreakable" : null;
    }

    public static boolean completePairs(ServerLevel level, Collection<BlockPos> positions) {
        return StructureCellPayload.completePairs(level, positions);
    }

    public static TransferBlockData normalize(TransferBlockData data) {
        var tag = data.blockEntityData();
        if (tag != null) {
            tag.putInt("x", 0);
            tag.putInt("y", 0);
            tag.putInt("z", 0);
        }
        return new TransferBlockData(data.state(), tag);
    }

    public static TransferBlockData read(ServerLevel level, BlockPos pos) {
        var entity = level.getBlockEntity(pos);
        return normalize(new TransferBlockData(level.getBlockState(pos), entity == null ? null : entity.saveWithFullMetadata(level.registryAccess())));
    }

    public static CompoundTag encode(ServerLevel level, TransferBlockData data) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        output.store("state", BlockState.CODEC, data.state());
        var result = output.buildResult();
        var entity = normalize(data).blockEntityData();
        if (entity != null) result.put("block_entity", entity);
        return result;
    }

    public static TransferBlockData decode(ServerLevel level, CompoundTag tag) {
        var input = TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag);
        var state = input.read("state", SavedBlockState.CODEC).orElseThrow();
        var entity = tag.getCompound("block_entity").orElse(null);
        if (state.hasBlockEntity() == (entity == null))
            throw new IllegalStateException("Incomplete block entity transfer image");
        return normalize(new TransferBlockData(state, entity));
    }

    public static void write(ServerLevel level, BlockPos pos, TransferBlockData data, int flags) {
        PayloadIsolation.write(level, pos, () -> BlockTransferState.write(level, pos, data.state(), data.blockEntityData(), flags));
        if (!read(level, pos).equals(normalize(data)))
            throw new IllegalStateException("Payload write mismatch at " + pos);
    }

    public static String digest(TransferBlockData data) {
        return digestEntity(data.blockEntityData());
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

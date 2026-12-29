package org.academy.internal.common.world.level.block.entity;

import org.academy.api.common.data.TagWriter;
import org.academy.api.common.data.TagReader;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.api.common.wireless.WirelessUser;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * @author cnlimiter
 */
public final class CatEngineBlockEntity extends BlockEntity implements WirelessUser {
    public int time;
    public float rot;
    public float oRot;
    public float tRot;
    public boolean enable = false;
    public float rH = 0;
    private @Nullable BlockPos connectedNodePos = null;

    public CatEngineBlockEntity(BlockPos p_155229_, BlockState p_155230_) {
        super(BlockEntityTypes.CAT_ENGINE.get(), p_155229_, p_155230_);
    }

    public static void tickAnim(Level level, BlockPos blockPos, BlockState ignoredBlockState, CatEngineBlockEntity e) {
        e.oRot = e.rot;
        var player = level.getNearestPlayer(blockPos.getX(), blockPos.getY(), blockPos.getZ(), 3, false);
        if (player != null) {
            var d0 = player.getX() - ((double) blockPos.getX() + 0.5D);
            var d1 = player.getZ() - ((double) blockPos.getZ() + 0.5D);
            e.tRot = (float) Mth.atan2(d1, d0);
        } else {
            e.tRot += 0.02F;
        }
        while (e.rot >= Mth.PI) {
            e.rot -= (Mth.TWO_PI);
        }

        while (e.rot < -Mth.PI) {
            e.rot += (Mth.TWO_PI);
        }

        while (e.tRot >= Mth.PI) {
            e.tRot -= (Mth.TWO_PI);
        }

        while (e.tRot < -Mth.PI) {
            e.tRot += (Mth.TWO_PI);
        }

        float f2 = e.tRot - e.rot;
        while (f2 >= Mth.PI) {
            f2 -= Mth.TWO_PI;
        }

        while (f2 < -Mth.PI) {
            f2 += (Mth.TWO_PI);
        }

        e.rot += f2 * 0.4F;
        ++e.time;
    }

    @Override
    public @Nullable BlockPos getConnectedNodePosition() {
        return connectedNodePos;
    }

    @Override
    public void setConnectedNodePosition(@Nullable BlockPos nodePos) {
        if (!Objects.equals(connectedNodePos, nodePos)) {
            connectedNodePos = nodePos;
            setChanged();
            if (level != null && !level.isClientSide()) {
                level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        return maxExtract;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        return 0;
    }

    @Override
    public int getEnergyStored() {
        return Integer.MAX_VALUE - 1;
    }

    @Override
    public int getMaxEnergyStorage() {
        return Integer.MAX_VALUE;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var output = new TagWriter(registries, tag);
        super.saveAdditional(tag, registries);
        if (connectedNodePos != null) {
            output.putLong("connected_node_pos", connectedNodePos.asLong());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var input = new TagReader(registries, tag);
        super.loadAdditional(tag, registries);
        connectedNodePos = null;
        input.getLong("connected_node_pos").ifPresent(nodePos -> connectedNodePos = BlockPos.of(nodePos));
    }
}

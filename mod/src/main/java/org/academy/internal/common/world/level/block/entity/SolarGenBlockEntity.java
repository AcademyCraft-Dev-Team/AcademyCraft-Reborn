package org.academy.internal.common.world.level.block.entity;

import org.academy.api.common.data.TagWriter;
import org.academy.api.common.data.TagReader;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.common.util.EnergyChargeHelper;
import org.academy.internal.common.world.level.block.GeothermalGenBlock;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class SolarGenBlockEntity extends BlockEntity implements WirelessUser, Container {
    private final EnergyUpdateThrottle energyUpdates = new EnergyUpdateThrottle();
    public final EnergyRate generation = new EnergyRate();
    private static final int MAX_ENERGY_STORAGE = 100_000;
    private static final int OUTPUT_TRANSFER_RATE = 1_000;
    public final AnimationState foldingState = new AnimationState();
    public final AnimationState unfoldingState = new AnimationState();
    public int ticks;
    public int energyStored;
    @Nullable
    private BlockPos connectedNodePos = null;
    private NonNullList<ItemStack> items = NonNullList.withSize(1, ItemStack.EMPTY);
    private State state = State.SUNNY;

    public SolarGenBlockEntity(BlockPos pos, BlockState blockState) {
        super(blockState.getBlock() instanceof GeothermalGenBlock
                ? BlockEntityTypes.GEOTHERMAL_GEN.get() : BlockEntityTypes.SOLAR_GEN.get(), pos, blockState);
    }

    public static void tick(Level level, BlockPos pos, BlockState ignoredState, SolarGenBlockEntity blockEntity) {
        if (!level.isClientSide()) blockEntity.energyUpdates.flush(blockEntity, blockEntity.energyStored);
        blockEntity.ticks++;

        var output = blockEntity.isGeothermal() ? blockEntity.geothermalOutput() : blockEntity.solarOutput(level, pos);
        if (level.isClientSide()) return;
        var before = blockEntity.energyStored;
        blockEntity.setEnergyStored(before + output);
        blockEntity.generation.recordGeneration(level.getGameTime(), before, blockEntity.energyStored,
                blockEntity.getMaxEnergyStorage());
        if (EnergyChargeHelper.transferToItem(blockEntity, blockEntity, 0, OUTPUT_TRANSFER_RATE) > 0) {
            blockEntity.setChanged();
        }
    }

    public boolean isGeothermal() {
        return getBlockState().getBlock() instanceof GeothermalGenBlock;
    }

    public int geothermalOutput() {
        return level == null ? 0 : GeneratorOutput.geothermal(level.getBlockState(worldPosition.below()));
    }

    private int solarOutput(Level level, BlockPos pos) {
        var target = level.getBrightness(LightLayer.SKY, pos) - level.getSkyDarken();
        var sunAngle = level.getSunAngle(1.0F);
        if (target > 0) {
            var offset = sunAngle < Mth.PI ? 0.0F : Mth.TWO_PI;
            sunAngle += (offset - sunAngle) * 0.2F;
            target = Math.round(target * Mth.cos(sunAngle));
        }

        var brightness = Mth.clamp(target, 0, 15);
        var hasBrightness = brightness != 0;
        foldingState.animateWhen(!hasBrightness, ticks);
        unfoldingState.animateWhen(hasBrightness, ticks);

        if (level.isRainingAt(pos) || level.isRainingAt(pos.above())) {
            state = State.RAINY;
        } else {
            if (hasBrightness) {
                state = State.SUNNY;
            } else {
                state = State.NIGHT;
            }
        }
        return GeneratorOutput.solar(brightness);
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
            if (level != null) {
                level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        var energyToExtract = Math.min(maxExtract, energyStored);
        if (energyToExtract <= 0) {
            return 0;
        }
        if (!simulate) {
            setEnergyStored(energyStored - energyToExtract);
        }
        return energyToExtract;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        return 0;
    }

    @Override
    public int getEnergyStored() {
        return energyStored;
    }

    public void setEnergyStored(int newEnergy) {
        var clamped = Mth.clamp(newEnergy, 0, getMaxEnergyStorage());
        if (clamped != energyStored) {
            energyStored = clamped;
            setChanged();
            if (level != null && !level.isClientSide()) {
                energyUpdates.markChanged();
            }
        }
    }

    @Override
    public int getMaxEnergyStorage() {
        return MAX_ENERGY_STORAGE;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var output = new TagWriter(registries, tag);
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        output.putInt("energy_stored", energyStored);
        if (connectedNodePos != null) {
            output.putLong("connected_node_pos", connectedNodePos.asLong());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var input = new TagReader(registries, tag);
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
        energyStored = input.getIntOr("energy_stored", 0);
        connectedNodePos = null;
        input.getLong("connected_node_pos").ifPresent(nodePos -> connectedNodePos = BlockPos.of(nodePos));
    }

    public AABB getRenderBoundingBox() {
        var pos = Vec3.atCenterOf(getBlockPos());
        var radius = 0.8;
        return new AABB(pos.x - radius, pos.y - radius, pos.z - radius, pos.x + radius, pos.y + radius, pos.z + radius);
    }

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return items.stream().allMatch(ItemStack::isEmpty);
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        var itemstack = ContainerHelper.removeItem(items, slot, amount);
        if (!itemstack.isEmpty()) {
            setChanged();
        }

        return itemstack;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) {
            stack.setCount(getMaxStackSize());
        }
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    public void clearContent() {
        items.clear();
    }

    public State getState() {
        return state;
    }

    public enum State {
        NIGHT, RAINY, SUNNY
    }
}
